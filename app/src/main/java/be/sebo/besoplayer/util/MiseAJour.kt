package be.sebo.besoplayer.util

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale

/**
 * Mise à jour de BesoPlayer (11/12/2026 ; proposée à l'ouverture depuis le 16/12/2026). Ici, seulement les règles,
 * sans Android (testées par MiseAJourTest) ; le travail (contrôle, téléchargement, vérification, installation) est
 * dans service/MiseAJourManager, le choix du moment dans PlayerViewModel, la fenêtre dans ui/components/FenetreMiseAJour.
 *
 * Source : le dépôt GitHub PUBLIC du code, sebo1982/BesoPlayer, depuis la 1.0.19 (15/12/2026, sebo1982 : « on va
 * rendre le 1er repo de besoplayer en public et les mises à jour partiront de là »). Jusqu'à la 1.0.18, c'était le
 * dépôt sebo1982/BesoPlayer-app (appli seule) : la 1.0.19 y a aussi été publiée pour que les appareils passent ici.
 * Chaque version est publiée avec l'étiquette « v<numéro>-<AAAAMMJJ> », jamais en pré-version, et l'appli sous le
 * nom « BesoPlayer.apk ». Le texte de la publication commence par sa note : « Nouveautés de la 1.2.1 : » puis un point
 * par ligne (« - … »), puis une ligne vide avant le reste (lien, empreinte) : c'est cette note que montre la fenêtre.
 *
 * Quand (sebo1982, 16/12/2026 : « le système de mise à jour me perturbe. Ne pourrait-on pas proposer la mise à jour au
 * lancement de l'apk plutôt que lorsqu'elle se ferme ? », puis « une note explicative pour la nouvelle version serait
 * top avec la proposition de mise à jour ») :
 *  - contrôle à l'ouverture de BesoPlayer et à chaque retour dans l'appli, au plus une fois par [PAUSE_CONTROLE_MS] ;
 *  - s'il y a plus récent, une fenêtre présente la version et ce qui change depuis celle de l'appareil, avec
 *    « Mettre à jour » et « Plus tard » ; rien ne se télécharge ni ne s'installe sans ce geste ;
 *  - jamais pendant une lecture (vidéo ou radio) : la fenêtre attend [CALME_MS] de suite sans lecture, appli à l'écran ;
 *  - « Plus tard », ou une installation annulée : plus de fenêtre avant le lendemain ([reportee]) ; Réglages > À propos
 *    reste ouvert à tout moment ;
 *  - à la première ouverture après une mise à jour, la note de la version installée s'affiche, sauf si elle a déjà été
 *    vue dans la fenêtre de proposition (version arrivée autrement : ancienne mise à jour, installation à la main).
 * Avant (11/12 au 16/12) : installation sans confirmation 1 min après avoir quitté l'appli, ou écran « Installer »
 * d'Android au milieu des menus de la télé.
 *
 * Contrôle léger (constaté le 16/12/2026) : la page publique « dernière version » de GitHub renvoie vers l'étiquette
 * de la dernière version, en une demi-seconde, hors de la limite de 60 lectures par heure de l'API (partagée par toute
 * la maison). L'API n'est lue que si cette étiquette est plus récente, pour les notes et le fichier.
 *
 * Garde-fous, dans l'ordre : numéro publié plus grand que celui de l'appli ; fichier venu de ce dépôt seulement ;
 * taille et empreinte SHA-256 annoncées par GitHub ; puis, sur l'appareil, même nom d'appli, numéro interne plus grand
 * et même signature (MiseAJourManager). Android refuse de toute façon une autre signature.
 *
 * Play Protect (vu sur le banc le 11/12) : une version que Google ne connaît pas encore est arrêtée par sa fenêtre
 * « Analyse recommandée » (Analyser, puis « Installer ») ; Android, lui, ne demande rien. Un refus = « Plus tard ».
 */
object MiseAJour {

    /** Page publique qui renvoie vers la dernière version publiée (hors API, sans limite de lecture). */
    const val ADRESSE_PAGE_DERNIERE = "https://github.com/sebo1982/BesoPlayer/releases/latest"

    /** Seul un renvoi vers une étiquette de ce dépôt est accepté. */
    const val DEBUT_PAGE_ETIQUETTE = "https://github.com/sebo1982/BesoPlayer/releases/tag/"

    /** Dernières versions publiées, avec leur note et leur fichier (API publique de GitHub). */
    const val ADRESSE_LISTE = "https://api.github.com/repos/sebo1982/BesoPlayer/releases?per_page=15"

    /** Seuls les fichiers de ce dépôt sont acceptés (l'ancien dépôt BesoPlayer-app ne l'est plus). */
    const val DEBUT_ADRESSE_FICHIER = "https://github.com/sebo1982/BesoPlayer/releases/download/"

    /** Nom du fichier de l'appli dans chaque version publiée. */
    const val NOM_FICHIER = "BesoPlayer.apk"

    /** Temps minimal entre deux contrôles au retour dans l'appli (« Rechercher une mise à jour » passe toujours). */
    const val PAUSE_CONTROLE_MS = 15L * 60 * 1000

    /** Temps de suite sans lecture avant de montrer la fenêtre : un changement de chaîne ne suffit pas. */
    const val CALME_MS = 5_000L

    /** Une note garde au plus tant de points ; une fenêtre montre au plus tant de versions. */
    const val NOTE_MAX_POINTS = 12
    const val NOTE_MAX_VERSIONS = 5

    /** Garde-fou : une appli publiée plus lourde que ceci n'est pas téléchargée (BesoPlayer pèse 12 Mo). */
    const val TAILLE_MAX = 200L * 1024 * 1024

    /** Une version publiée, lue dans la réponse de GitHub, avec sa note (un point par élément). */
    data class Publication(
        val numero: String,
        val etiquette: String,
        val titre: String,
        val adresse: String,
        val taille: Long,
        val sha256: String?,
        val note: List<String> = emptyList()
    )

    /** Ce qui change dans une version, en quelques points. */
    data class Nouveautes(val numero: String, val points: List<String>)

    enum class Sorte {
        /** Une version plus récente est proposée : « Mettre à jour » ou « Plus tard ». */
        PROPOSITION,
        /** La version vient d'être installée : ce qui a changé, « OK ». */
        INSTALLEE
    }

    /**
     * La fenêtre de mise à jour. [numero] : la version proposée ou installée ; [avant] : celle de l'appareil (ou celle
     * d'avant l'installation) ; [nouveautes] : la plus récente d'abord ; [taille] : en octets, 0 si inconnue.
     */
    data class Fenetre(
        val sorte: Sorte,
        val numero: String,
        val avant: String,
        val nouveautes: List<Nouveautes>,
        val taille: Long = 0L
    )

    /** Après une mise à jour : la fenêtre de ce qui a changé (ou null), et le message court qui la remplace sinon. */
    data class Apres(val fenetre: Fenetre?, val message: String)

    /** Où en est la mise à jour, pour la fenêtre et les Réglages. */
    sealed class Etat {
        /** Rien de fait depuis l'ouverture de l'appli. */
        object Inconnu : Etat()
        object Verification : Etat()
        data class AJour(val controle: Long) : Etat()
        /** Plus récente, pas encore téléchargée (elle le sera sur « Mettre à jour »). */
        data class Disponible(val numero: String) : Etat()
        data class Telechargement(val numero: String, val pourcent: Int) : Etat()
        data class Prete(val numero: String) : Etat()
        data class Installation(val numero: String) : Etat()
        data class Echec(val message: String) : Etat()
    }

    /** Lit la dernière version publiée ; null si la réponse est illisible, sans appli, ou une pré-version. */
    fun lirePublication(json: String?): Publication? =
        lireRacine(json)?.takeIf { it.isJsonObject }?.asJsonObject?.let { lireObjet(it) }

    /** Lit la liste des versions publiées (pré-versions, brouillons et versions sans appli écartés). */
    fun lireListe(json: String?): List<Publication> {
        val racine = lireRacine(json)?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return racine.mapNotNull { e -> e.takeIf { it.isJsonObject }?.asJsonObject?.let { lireObjet(it) } }
    }

    /** La plus récente d'une liste de versions, par numéro ; null si la liste est vide. */
    fun plusRecente(publications: List<Publication>): Publication? =
        publications.maxWithOrNull { a, b -> comparer(a.numero, b.numero) }

    /**
     * Renvoi de la page « dernière version » -> étiquette (« …/releases/tag/v1.2.1-20261216 » -> « v1.2.1-20261216 ») ;
     * null si le renvoi mène ailleurs que vers une étiquette de ce dépôt.
     */
    fun etiquetteDepuisRenvoi(adresse: String?): String? {
        var a = adresse?.trim() ?: return null
        if (a.startsWith("/sebo1982/BesoPlayer/releases/tag/")) a = "https://github.com$a"
        if (!a.startsWith(DEBUT_PAGE_ETIQUETTE)) return null
        val etiquette = a.substring(DEBUT_PAGE_ETIQUETTE.length).substringBefore('?').substringBefore('#').trimEnd('/')
        return etiquette.takeIf { it.isNotEmpty() && '/' !in it }
    }

    /**
     * La note d'une version, tirée du texte de sa publication : le paragraphe qui commence par « Nouveautés » (titre
     * « Nouveautés de la 1.2.0 : » retiré), un point par ligne, sans marques de mise en forme. Si ce paragraphe n'est
     * qu'un titre, la liste est le paragraphe suivant. Le reste du texte (lien, empreinte) n'est pas pour la fenêtre.
     * Sans paragraphe « Nouveautés », pas de note. Les publications 1.0.4 à 1.0.18 commencent par une ligne technique
     * (« Version finale signée de BesoPlayer 1.0.18 … à partir de la version a885991 », lu le 16/12/2026), qui n'a pas
     * sa place dans la fenêtre ; leur note est le paragraphe « Nouveautés depuis la 1.0.17 : » qui suit.
     */
    fun noteDeVersion(corps: String?): List<String> {
        if (corps.isNullOrBlank()) return emptyList()
        val lignes = corps.replace("\r", "").lines().map { it.trim() }.filterNot { it.startsWith("<!--") }
        val paragraphes = mutableListOf<List<String>>()
        var courant = mutableListOf<String>()
        for (l in lignes) {
            if (l.isEmpty()) {
                if (courant.isNotEmpty()) paragraphes += courant
                courant = mutableListOf()
            } else {
                courant += l
            }
        }
        if (courant.isNotEmpty()) paragraphes += courant
        val indice = paragraphes.indexOfFirst { estTitreNouveautes(it.first()) }
        if (indice < 0) return emptyList()
        val points = paragraphes[indice].drop(1).mapNotNull { nettoyer(it).takeIf { p -> p.isNotEmpty() } }
        if (points.isNotEmpty()) return points.take(NOTE_MAX_POINTS)
        // Un titre seul, puis la liste
        return paragraphes.getOrNull(indice + 1).orEmpty()
            .mapNotNull { nettoyer(it).takeIf { p -> p.isNotEmpty() } }
            .take(NOTE_MAX_POINTS)
    }

    /** « Nouveautés de la 1.2.0 : », « ## Nouveautés », « **Nouveautés** » : le titre de la note. */
    private fun estTitreNouveautes(ligne: String): Boolean =
        ligne.trimStart('#', '*', ' ').startsWith("Nouveaut", ignoreCase = true)

    private fun estPuce(ligne: String): Boolean =
        ligne.startsWith("- ") || ligne.startsWith("* ") || ligne.startsWith("• ")

    private fun nettoyer(ligne: String): String {
        var l = ligne.trim().trimStart('#').trim()
        if (estPuce(l)) l = l.substring(2).trim()
        l = l.replace("**", "").replace("__", "").replace("`", "")
        // Lien [texte](adresse) -> texte
        l = Regex("""\[([^\]]+)]\([^)]*\)""").replace(l) { it.groupValues[1] }
        return l.trim()
    }

    /**
     * Ce qui change après la version [depuis] (exclue), jusqu'à [jusqua] (comprise, ou sans limite si null) : la plus
     * récente d'abord, au plus [NOTE_MAX_VERSIONS] versions ; une version sans note lisible est sautée.
     */
    fun nouveautes(publications: List<Publication>, depuis: String, jusqua: String? = null): List<Nouveautes> =
        publications
            .filter { estPlusRecente(it.numero, depuis) && (jusqua == null || comparer(it.numero, jusqua) <= 0) }
            .distinctBy { it.numero }
            .sortedWith { a, b -> comparer(b.numero, a.numero) }
            .filter { it.note.isNotEmpty() }
            .take(NOTE_MAX_VERSIONS)
            .map { Nouveautes(it.numero, it.note) }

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

    /** Faut-il contrôler en revenant dans l'appli ? (jamais contrôlé, pause passée, ou horloge revenue en arrière) */
    fun doitControler(dernierControle: Long, maintenant: Long): Boolean =
        dernierControle <= 0L || maintenant < dernierControle || maintenant - dernierControle >= PAUSE_CONTROLE_MS

    /**
     * « Plus tard » vaut jusqu'au lendemain. [jourReport] et [jourActuel] : jours du calendrier de l'appareil
     * (0 = jamais reportée). Une horloge revenue en arrière ne bloque pas.
     */
    fun reportee(jourReport: Long, jourActuel: Long): Boolean = jourReport > 0L && jourActuel == jourReport

    /** À la première ouverture après une mise à jour, faut-il montrer ce qui a changé ? */
    fun noteApresAMontrer(versionVue: String?, versionActuelle: String, noteVuePour: String?): Boolean =
        versionVue != null && comparer(versionActuelle, versionVue) > 0 && noteVuePour != versionActuelle

    /**
     * Ce qui va se passer en touchant « Mettre à jour », écrit dans la fenêtre avant le geste. Depuis Android 10, une
     * appli ne peut plus se rouvrir seule (developer.android.com/guide/components/activities/background-starts, lu le
     * 16/12/2026), sauf par une notification touchée ; Android 9 et avant la laisse se rouvrir.
     * [sansConfirmation] : Android 12+ et BesoPlayer autorisé à installer ; [sdk] : version d'Android ;
     * [notifications] : les notifications de BesoPlayer sont permises.
     */
    fun texteInstallation(sansConfirmation: Boolean, sdk: Int, tele: Boolean, notifications: Boolean): String {
        val rouvrir = when {
            sdk < 29 -> "BesoPlayer se rouvrira ensuite tout seul."
            tele || !notifications -> "Rouvrez ensuite BesoPlayer."
            else -> "Une notification vous permettra ensuite de le rouvrir."
        }
        return if (sansConfirmation) "BesoPlayer va se fermer quelques secondes pour s'installer. $rouvrir"
        else "Android va vous demander de confirmer avec « Installer ». $rouvrir"
    }

    /** « 12,2 Mo » ; vide si la taille est inconnue. */
    fun texteTaille(octets: Long): String =
        if (octets <= 0L) "" else String.format(Locale.FRANCE, "%.1f Mo", octets / 1_048_576.0)

    /** Phrase des Réglages. [controle] : date du dernier contrôle déjà mise en forme (« 11/12 à 16:40 »), ou null. */
    fun texteEtat(etat: Etat, controle: String?): String = when (etat) {
        Etat.Inconnu -> if (controle != null) "Dernier contrôle : le $controle" else "Aucune recherche pour l'instant"
        Etat.Verification -> "Recherche d'une nouvelle version…"
        is Etat.AJour -> if (controle != null) "BesoPlayer est à jour (vérifié le $controle)" else "BesoPlayer est à jour"
        is Etat.Disponible -> "Version ${etat.numero} disponible"
        is Etat.Telechargement -> "Téléchargement de la version ${etat.numero}… ${etat.pourcent} %"
        is Etat.Prete -> "Version ${etat.numero} prête à installer"
        is Etat.Installation -> "Installation de la version ${etat.numero}…"
        is Etat.Echec -> etat.message
    }

    /** Message court à la première ouverture après une mise à jour ; null s'il n'y a rien à dire. */
    fun messageApres(versionVue: String?, versionActuelle: String): String? =
        if (versionVue != null && comparer(versionActuelle, versionVue) > 0) "BesoPlayer est passé en version $versionActuelle" else null

    private fun lireRacine(json: String?): JsonElement? {
        if (json.isNullOrBlank()) return null
        return try {
            // Gson 2.8.5 dans l'appli : JsonParser().parse (parseString n'existe qu'à partir de 2.8.6)
            @Suppress("DEPRECATION")
            JsonParser().parse(json)
        } catch (e: Exception) {
            null
        }
    }

    private fun lireObjet(racine: JsonObject): Publication? {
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
            sha256 = texte(fichier, "digest")?.let { empreinteDepuisDigest(it) },
            note = noteDeVersion(texte(racine, "body"))
        )
    }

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
