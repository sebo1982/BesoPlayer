package be.sebo.besoplayer.util

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Mise à jour automatique de BesoPlayer (11/12/2026, Sébastien : « peux-tu ajouter la mise à jour automatique via ce
 * nouveau dépôt »). Ici, seulement les règles, sans Android (testées par MiseAJourTest) ; le travail (contrôle,
 * téléchargement, vérification, installation) est dans service/MiseAJourManager.
 *
 * Source : le dépôt GitHub PUBLIC du code, sebo1982/BesoPlayer, depuis la 1.0.19 (15/12/2026, SÉBASTIEN : « on va
 * rendre le 1er repo de besoplayer en public et les mises à jour partiront de là »). Jusqu'à la 1.0.18, c'était le
 * dépôt sebo1982/BesoPlayer-app (appli seule) : la 1.0.19 y a aussi été publiée pour que les appareils passent ici.
 * Chaque version est publiée avec l'étiquette « v<numéro>-<AAAAMMJJ> », jamais en pré-version, et l'appli sous le
 * nom « BesoPlayer.apk ». La lecture passe par l'API publique de GitHub, sans clé (60 demandes par heure et par
 * adresse : un contrôle toutes les 6 h par appareil en est très loin).
 *
 * Garde-fous, dans l'ordre : numéro publié plus grand que celui de l'appli ; fichier venu de ce dépôt seulement ;
 * taille et empreinte SHA-256 annoncées par GitHub ; puis, sur l'appareil, même nom d'appli, numéro interne plus grand
 * et même signature (MiseAJourManager). Android refuse de toute façon une autre signature.
 *
 * Play Protect (vu sur le banc le 11/12) : une version que Google ne connaît pas encore est arrêtée par sa fenêtre
 * « Analyse recommandée » (Analyser, puis « Installer ») ; Android, lui, ne demande rien. Un refus = 6 h d'attente.
 *
 * Quand installer (Sébastien, 08/12/2026, proposition retenue le 11/12) : jamais pendant une lecture (vidéo ou radio).
 *  - Android 12 et plus récent, BesoPlayer autorisé à installer des applis : sans aucune confirmation, quand
 *    BesoPlayer est quitté depuis au moins [ABSENCE_MS] (l'appli se ferme en s'installant : pas sous les doigts).
 *  - Sinon (télé Android 9, première fois, autorisation pas encore donnée) : Android demande de confirmer ; on ne le
 *    lui fait demander qu'appli ouverte, sans lecture depuis 30 s, et au plus une fois toutes les [INTERVALLE_MS].
 */
object MiseAJour {

    /** Dernière version publiée (API publique de GitHub). */
    const val ADRESSE_DERNIERE = "https://api.github.com/repos/sebo1982/BesoPlayer/releases/latest"

    /** Seuls les fichiers de ce dépôt sont acceptés (l'ancien dépôt BesoPlayer-app ne l'est plus). */
    const val DEBUT_ADRESSE_FICHIER = "https://github.com/sebo1982/BesoPlayer/releases/download/"

    /** Nom du fichier de l'appli dans chaque version publiée. */
    const val NOM_FICHIER = "BesoPlayer.apk"

    /** Temps entre deux contrôles, et entre deux demandes de confirmation. */
    const val INTERVALLE_MS = 6L * 60 * 60 * 1000

    /** Temps hors de BesoPlayer avant une installation sans confirmation (un aller-retour rapide ne suffit pas). */
    const val ABSENCE_MS = 60_000L

    /** Garde-fou : une appli publiée plus lourde que ceci n'est pas téléchargée (BesoPlayer pèse 12 Mo). */
    const val TAILLE_MAX = 200L * 1024 * 1024

    /** Une version publiée, lue dans la réponse de GitHub. */
    data class Publication(
        val numero: String,
        val etiquette: String,
        val titre: String,
        val adresse: String,
        val taille: Long,
        val sha256: String?
    )

    /** Où en est la mise à jour, pour les Réglages. */
    sealed class Etat {
        /** Rien de fait depuis l'ouverture de l'appli. */
        object Inconnu : Etat()
        object Verification : Etat()
        data class AJour(val controle: Long) : Etat()
        /** Plus récente, pas encore téléchargée (réseau mobile : on attend le Wi-Fi). */
        data class Disponible(val numero: String) : Etat()
        data class Telechargement(val numero: String, val pourcent: Int) : Etat()
        data class Prete(val numero: String) : Etat()
        data class Installation(val numero: String) : Etat()
        data class Echec(val message: String) : Etat()
    }

    enum class Geste { RIEN, INSTALLER_SANS_ECRAN, DEMANDER_A_L_ECRAN }

    /** Lit la dernière version publiée ; null si la réponse est illisible, sans appli, ou une pré-version. */
    fun lirePublication(json: String?): Publication? {
        if (json.isNullOrBlank()) return null
        val racine = try {
            // Gson 2.8.5 dans l'appli : JsonParser().parse (parseString n'existe qu'à partir de 2.8.6)
            @Suppress("DEPRECATION")
            JsonParser().parse(json).takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        if (booleen(racine, "draft") || booleen(racine, "prerelease")) return null
        val etiquette = texte(racine, "tag_name") ?: return null
        val numero = numeroEtiquette(etiquette) ?: return null
        val fichiers = racine.get("assets")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val fichier = fichiers.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
            .firstOrNull { texte(it, "name") == NOM_FICHIER } ?: return null
        val adresse = texte(fichier, "browser_download_url") ?: return null
        if (!adresse.startsWith(DEBUT_ADRESSE_FICHIER)) return null
        val taille = nombre(fichier, "size")
        if (taille > TAILLE_MAX) return null
        return Publication(
            numero = numero,
            etiquette = etiquette,
            titre = texte(racine, "name") ?: etiquette,
            adresse = adresse,
            taille = taille,
            sha256 = texte(fichier, "digest")?.let { empreinteDepuisDigest(it) }
        )
    }

    /** « v1.0.13-20261212 » -> « 1.0.13 » ; null si l'étiquette ne commence pas par un numéro. */
    fun numeroEtiquette(etiquette: String): String? =
        Regex("""^[vV]?(\d+(?:\.\d+)*)""").find(etiquette.trim())?.groupValues?.get(1)

    /** Compare deux numéros chiffre par chiffre (« 1.0.10 » > « 1.0.9 ») ; les morceaux absents valent 0. */
    fun comparer(a: String, b: String): Int {
        val pa = morceaux(a)
        val pb = morceaux(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    /** Le numéro publié est-il plus récent que celui de l'appli installée ? */
    fun estPlusRecente(publiee: String, installee: String): Boolean {
        val n = numeroEtiquette(installee) ?: return true
        return comparer(publiee, n) > 0
    }

    /** « sha256:ABC… » (champ digest de GitHub) -> « abc… » ; null si ce n'est pas une empreinte SHA-256. */
    fun empreinteDepuisDigest(digest: String): String? {
        val d = digest.trim()
        if (!d.startsWith("sha256:", ignoreCase = true)) return null
        val hex = d.substring(7).lowercase()
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /** Empreinte du fichier téléchargé conforme à celle annoncée (sans annonce : la signature décidera). */
    fun empreinteConforme(annoncee: String?, calculee: String): Boolean =
        annoncee == null || annoncee.equals(calculee.trim(), ignoreCase = true)

    /** Faut-il contrôler maintenant ? (jamais contrôlé, 6 h passées, ou horloge revenue en arrière) */
    fun doitVerifier(dernierControle: Long, maintenant: Long): Boolean =
        dernierControle <= 0L || maintenant < dernierControle || maintenant - dernierControle >= INTERVALLE_MS

    /**
     * Que faire d'une version prête ? [visible] : BesoPlayer à l'écran, ou quitté depuis moins de [ABSENCE_MS].
     * [sansConfirmation] : Android 12+ et BesoPlayer autorisé à installer des applis. [demandeRecente] : Android a
     * déjà demandé de confirmer il y a moins de [INTERVALLE_MS] (refus ou oubli : on ne harcèle pas).
     */
    fun geste(
        auto: Boolean,
        prete: Boolean,
        lectureEnCours: Boolean,
        visible: Boolean,
        sansConfirmation: Boolean,
        demandeRecente: Boolean
    ): Geste = when {
        !auto || !prete || lectureEnCours -> Geste.RIEN
        // Refusée il y a moins de 6 h (Play Protect « Ne pas installer », vu sur le banc le 11/12) : on attend,
        // sinon la fenêtre de Play Protect reviendrait à chaque tour de la boucle
        demandeRecente -> Geste.RIEN
        sansConfirmation && !visible -> Geste.INSTALLER_SANS_ECRAN
        sansConfirmation -> Geste.RIEN
        visible -> Geste.DEMANDER_A_L_ECRAN
        else -> Geste.RIEN
    }

    /** Phrase des Réglages. [controle] : date du dernier contrôle déjà mise en forme (« 11/12 à 16:40 »), ou null. */
    fun texteEtat(etat: Etat, controle: String?, sansConfirmation: Boolean): String = when (etat) {
        Etat.Inconnu -> if (controle != null) "Dernier contrôle : le $controle" else "Aucune recherche pour l'instant"
        Etat.Verification -> "Recherche d'une nouvelle version…"
        is Etat.AJour -> if (controle != null) "BesoPlayer est à jour (vérifié le $controle)" else "BesoPlayer est à jour"
        is Etat.Disponible -> "Version ${etat.numero} disponible : elle se téléchargera en Wi-Fi"
        is Etat.Telechargement -> "Téléchargement de la version ${etat.numero}… ${etat.pourcent} %"
        is Etat.Prete ->
            if (sansConfirmation) "Version ${etat.numero} prête : elle s'installera quand vous quitterez BesoPlayer, si rien ne joue"
            else "Version ${etat.numero} prête à installer"
        is Etat.Installation -> "Installation de la version ${etat.numero}…"
        is Etat.Echec -> etat.message
    }

    /** Message affiché à la première ouverture après une mise à jour ; null s'il n'y a rien à dire. */
    fun messageApres(versionVue: String?, versionActuelle: String): String? =
        if (versionVue != null && comparer(versionActuelle, versionVue) > 0) "BesoPlayer est passé en version $versionActuelle" else null

    private fun morceaux(n: String): List<Int> =
        n.trim().split('.').map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }

    private fun texte(o: JsonObject, cle: String): String? =
        o.get(cle)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private fun booleen(o: JsonObject, cle: String): Boolean =
        o.get(cle)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean == true

    private fun nombre(o: JsonObject, cle: String): Long {
        val e: JsonElement = o.get(cle)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber } ?: return 0L
        return try { e.asLong } catch (x: Exception) { 0L }
    }
}
