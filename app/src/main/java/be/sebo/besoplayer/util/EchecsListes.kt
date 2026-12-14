package be.sebo.besoplayer.util

/**
 * Listes refusées par un serveur (07/12/2026).
 *
 * Règle de Sébastien (07/12/2026) : « un compte qui refuse le téléchargement de la liste pourra recommencer 24 h plus
 * tard et non 15 min. Si à la 2e fois le compte ne se recharge toujours pas, il faudrait que le compte soit signalé en
 * erreur et ne soit plus retéléchargé ».
 *
 * Avant : une liste refusée n'était pas notée « à jour », et la boucle des 15 min la redemandait toutes les 15 min,
 * sans fin. Désormais, pour chaque liste (un compte et un type : chaînes, films, séries, ou la liste M3U entière) :
 *  - un refus = nouvel essai automatique 24 h après ;
 *  - un 2e refus de suite = plus aucun essai automatique, et le compte est signalé en erreur dans Comptes ;
 *  - une liste reçue efface tout, comme « Actualiser » sur le compte (seul moyen de réessayer après l'erreur).
 * Depuis le 07/12 13:30 (Sébastien) : au 2e refus, le compte est DÉSACTIVÉ (il sort des sections et de la recherche),
 * et sa carte dans Comptes dit depuis quand et pourquoi ; le réactiver (ou « Actualiser ») efface ses refus.
 * Seules les mises à jour automatiques comptent (une ancienne liste existe sur l'appareil) : un premier chargement
 * ou « Actualiser » passent toujours. Une liste vide reçue alors que l'ancienne avait des titres compte comme un
 * refus : elle ne remplace pas l'ancienne (un compte expiré répond souvent par une liste vide).
 * Depuis le 07/12 13:31 (Sébastien, « oui » aux 2 propositions de 12:50) :
 *  - une liste qui s'effondre (moins de 10 % de l'ancienne, quand l'ancienne avait au moins 100 titres) compte aussi
 *    comme un refus et ne la remplace pas : un fournisseur remplace souvent toute la liste par 1 ou 2 lignes du genre
 *    « abonnement expiré » (cas probable d'Iplay, une seule ligne) ;
 *  - un compte dont l'abonnement est fini (date donnée par le portail Stalker, util/FinAbonnement) passe en erreur dès
 *    le 1er refus, avec « Abonnement fini le … » (raison qui commence par [RAISON_FIN]).
 * Depuis le 14/12/2026 (règle de SÉBASTIEN, 10:58 : « conserver les liens déjà chargés tant que le compte accepte la
 * connexion », complétée à 12:00) : une réponse VIDE d'un compte qui accepte encore la connexion ([apresVide] : session
 * Stalker donnée et box pas refusée, compte Xtream reconnu et actif, fichier M3U reçu) garde l'ancienne liste et attend
 * 24 h avant le nouvel essai, mais ne compte plus jamais pour désactiver le compte. Avant, 2 jours de réponses vides
 * (compte « pure ») le désactivaient, ce qui cachait aussi les listes gardées. Un abonnement fini (date passée) désactive
 * toujours dès le 1er refus ; une erreur, un refus de connexion ou une liste effondrée comptent toujours.
 */
object EchecsListes {

    /** Fichier de réglages où les refus sont notés (propre à l'appareil, hors sauvegarde). */
    const val FICHIER = "echecs_listes"

    /** Attente avant un nouvel essai automatique après un refus. */
    const val ATTENTE_MS = 24L * 60 * 60 * 1000

    /** Refus de suite qui mettent le compte en erreur. */
    const val REFUS_AVANT_ERREUR = 2

    /** Type de la liste entière d'un compte M3U ou Enigma (une seule liste, sans chaînes, films et séries à part). */
    const val TYPE_M3U = "m3u"

    /** [raison] : message clair du dernier refus (sans adresse ni identifiant), vide pour un état écrit avant le 07/12 13:30. */
    data class Etat(val refus: Int, val dernierRefus: Long, val raison: String = "")

    /** Compte en erreur, pour sa carte dans Comptes : listes refusées, raison et instant du dernier refus. */
    data class Erreur(val types: List<String>, val raison: String, val depuis: Long)

    /** Début de la raison d'un refus quand l'abonnement est fini : « Abonnement fini le 05/12/2026 ». */
    const val RAISON_FIN = "Abonnement fini le "

    /** Ancienne liste à partir de laquelle une chute brutale compte comme un refus. */
    const val MINIMUM_ANCIENNE = 100

    fun cle(compteId: Long, type: String): String = "${compteId}_$type"

    /** Refus noté parce que l'abonnement du compte est fini (date passée, donnée par le portail). */
    fun finAbonnement(etat: Etat?): Boolean = etat != null && etat.refus >= 1 && etat.raison.startsWith(RAISON_FIN)

    /**
     * Début de la raison notée pour une réponse VIDE d'un compte qui accepte encore la connexion (14/12/2026) : elle fait
     * attendre 24 h avant le nouvel essai automatique, mais ne compte jamais pour désactiver le compte.
     */
    const val RAISON_VIDE = "Réponse vide : "

    /** Le dernier refus noté est-il une réponse vide d'un compte qui acceptait la connexion ([apresVide]) ? */
    fun reponseVide(etat: Etat?): Boolean = etat != null && etat.raison.startsWith(RAISON_VIDE)

    /** En erreur : 2 refus de suite, ou un seul quand l'abonnement est fini. Jamais pour des réponses vides (14/12/2026). */
    fun enErreur(etat: Etat?): Boolean =
        etat != null && !reponseVide(etat) && (etat.refus >= REFUS_AVANT_ERREUR || finAbonnement(etat))

    /** La nouvelle liste s'effondre-t-elle (moins de 10 % de l'ancienne, ancienne d'au moins 100 titres) ? */
    fun effondree(nouvelle: Int, ancienne: Int): Boolean = ancienne >= MINIMUM_ANCIENNE && nouvelle * 10L < ancienne

    /**
     * Raison notée quand une mise à jour refuse une liste reçue : vide, ou effondrée. Ex. « Liste réduite à 1 titre au
     * lieu de 2 300 » (nombres groupés par une espace insécable, pour ne jamais être coupés en fin de ligne).
     */
    fun raisonListe(nouvelle: Int, ancienne: Int): String = when {
        nouvelle <= 0 && ancienne <= 0 -> "aucune liste reçue"
        nouvelle <= 0 -> "Liste vide au lieu de ${nombre(ancienne)} titres"
        else -> "Liste réduite à ${nombre(nouvelle)} ${if (nouvelle > 1) "titres" else "titre"} au lieu de ${nombre(ancienne)}"
    }

    private fun nombre(n: Int): String =
        String.format(java.util.Locale.FRANCE, "%,d", n).replace(' ', ' ').replace(' ', ' ')

    /**
     * Une mise à jour automatique peut-elle partir ? Oui sans refus noté ; non en erreur ; sinon 24 h après le refus.
     * Une horloge revenue de plus de 24 h en arrière (télé remise à l'heure) ne bloque pas la liste pour toujours.
     */
    fun peutRessayer(etat: Etat?, maintenant: Long): Boolean = when {
        etat == null || etat.refus <= 0 -> true
        enErreur(etat) -> false
        else -> maintenant - etat.dernierRefus >= ATTENTE_MS || maintenant + ATTENTE_MS < etat.dernierRefus
    }

    /**
     * Un refus de plus. Depuis le 14/12/2026, une réponse vide notée juste avant ([apresVide]) ne compte pas : le compte
     * acceptait alors la connexion, la série de refus repart de zéro.
     */
    fun apresRefus(etat: Etat?, maintenant: Long, raison: String = ""): Etat {
        val avant = if (etat == null || reponseVide(etat)) 0 else etat.refus
        return Etat(avant + 1, maintenant, raison.replace('\n', ' ').trim())
    }

    /**
     * Réponse vide d'un compte qui accepte encore la connexion (règle de SÉBASTIEN, 14/12/2026) : l'ancienne liste reste,
     * le nouvel essai automatique attend 24 h comme après un refus, et le compte n'est jamais désactivé, même après
     * plusieurs réponses vides de suite. Un refus noté avant est oublié : la connexion vient d'être acceptée.
     */
    fun apresVide(maintenant: Long, raison: String = ""): Etat =
        Etat(1, maintenant, RAISON_VIDE + raison.replace('\n', ' ').trim())

    /**
     * Un compte Xtream accepte-t-il la connexion (14/12/2026) ? Identifiants reconnus (« auth » 1) et abonnement actif
     * (statut « Active », ou absent chez les serveurs qui ne le donnent pas). « Expired », « Banned », « Disabled » : non.
     */
    fun xtreamAccepte(auth: Int?, statut: String?): Boolean =
        auth == 1 && (statut.isNullOrBlank() || statut.trim().equals("Active", ignoreCase = true))

    /**
     * Un échec compte-t-il comme un refus du compte ? Non quand l'appareil n'a pas internet ([internetValide] faux :
     * box redémarrée, Wi-Fi coupé) : ce n'est pas le serveur qui refuse, et une coupure de deux jours mettrait sinon
     * tous les comptes en erreur. Oui quand internet marche, ou quand Android ne peut pas le dire (null).
     */
    fun refusACompter(internetValide: Boolean?): Boolean = internetValide != false

    /** « 2;1765100000000;Le serveur ne répond pas (délai dépassé). » (raison facultative, la seule partie qui peut contenir « ; ») */
    fun texte(etat: Etat): String =
        if (etat.raison.isBlank()) "${etat.refus};${etat.dernierRefus}" else "${etat.refus};${etat.dernierRefus};${etat.raison}"

    fun lire(texte: String?): Etat? {
        val parts = texte?.split(';', limit = 3) ?: return null
        if (parts.size < 2) return null
        val refus = parts[0].toIntOrNull() ?: return null
        val instant = parts[1].toLongOrNull() ?: return null
        return Etat(refus, instant, parts.getOrNull(2).orEmpty())
    }

    /**
     * Comptes en erreur, d'après le contenu du fichier de réglages (clé « compte_type » -> texte) : listes refusées
     * 2 fois de suite (dans l'ordre chaînes, films, séries, liste M3U), raison et instant du refus le plus récent.
     */
    fun erreursDetaillees(entrees: Map<String, String?>): Map<Long, Erreur> =
        entrees.mapNotNull { (k, v) ->
            val id = k.substringBefore('_').toLongOrNull() ?: return@mapNotNull null
            val type = k.substringAfter('_', "")
            val etat = lire(v)
            if (type.isEmpty() || etat == null || !enErreur(etat)) null else Triple(id, type, etat)
        }
            .groupBy { it.first }
            .mapValues { (_, lignes) ->
                val types = lignes.map { it.second }.distinct()
                    .sortedBy { ORDRE.indexOf(it).let { i -> if (i < 0) ORDRE.size else i } }
                val dernier = lignes.maxByOrNull { it.third.dernierRefus }!!.third
                Erreur(types, dernier.raison, dernier.dernierRefus)
            }

    /** Listes en erreur, par compte (types seuls). */
    fun erreursParCompte(entrees: Map<String, String?>): Map<Long, List<String>> =
        erreursDetaillees(entrees).mapValues { it.value.types }

    /** Clés des refus notés pour un compte (« 1_ » ne prend pas « 15_ »). */
    fun clesDuCompte(cles: Collection<String>, compteId: Long): List<String> =
        cles.filter { it.startsWith("${compteId}_") }

    /**
     * Ligne de la carte du compte dans Comptes (règle de Sébastien, 07/12/2026 13:07 : « quand une liste ne se
     * télécharge pas au bout de deux essais, elle pourrait être désactivée et avoir un message erreur dans le menu
     * compte »). Compte désactivé : depuis quand, quoi, pourquoi, et comment réessayer.
     */
    fun messageCarte(erreur: Erreur, compteActif: Boolean, fuseau: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        // Abonnement fini (07/12/2026 13:31) : la date d'abord, puis ce qui a été refusé (1 seul refus suffit)
        if (erreur.raison.startsWith(RAISON_FIN)) {
            val fin = erreur.raison.trim().removeSuffix(".")
            val quoi = erreur.types.map { nomListe(it) }.distinct()
                .let { if (it.isEmpty() || it == listOf("liste")) "Liste refusée" else "Refusé : " + it.joinToString(", ") }
            return if (compteActif) {
                "⚠️ $fin · $quoi · plus de mise à jour automatique · Actualiser (↻) pour réessayer"
            } else {
                val format = java.text.SimpleDateFormat("dd/MM 'à' HH:mm", java.util.Locale.FRANCE).apply { timeZone = fuseau }
                "⚠️ Désactivé le ${format.format(java.util.Date(erreur.depuis))} · $fin · $quoi · Réactiver le compte pour réessayer"
            }
        }
        val raison = erreur.raison.trim().removeSuffix(".").trim().let { if (it.isEmpty()) "" else " ($it)" }
        return if (compteActif) {
            "⚠️ ${resume(erreur.types)}$raison · plus de mise à jour automatique · Actualiser (↻) pour réessayer"
        } else {
            val format = java.text.SimpleDateFormat("dd/MM 'à' HH:mm", java.util.Locale.FRANCE).apply { timeZone = fuseau }
            "⚠️ Désactivé le ${format.format(java.util.Date(erreur.depuis))} · ${resume(erreur.types)}$raison · " +
                "Réactiver le compte pour réessayer"
        }
    }

    private val ORDRE = listOf("live", "vod", "series", TYPE_M3U)

    fun nomListe(type: String): String = when (type) {
        "live" -> "chaînes"
        "vod" -> "films"
        "series" -> "séries"
        else -> "liste"
    }

    /** Ligne de la carte du compte : « Liste refusée 2 fois de suite » ou « Refusé 2 fois de suite : films, séries ». */
    fun resume(types: List<String>): String {
        val noms = types.map { nomListe(it) }.distinct()
        return if (noms.isEmpty() || noms == listOf("liste")) "Liste refusée 2 fois de suite"
        else "Refusé 2 fois de suite : " + noms.joinToString(", ")
    }

    /**
     * La liste reçue d'une mise à jour, ou null si c'est un refus : rien reçu, ou, quand une ancienne liste existe
     * ([miseAJourAutomatique], [ancienne] = son nombre de titres), une liste vide ou effondrée ([effondree]). Un
     * premier chargement reste toujours accepté, même vide (compte sans séries).
     * Depuis le 14/12/2026 (règle de SÉBASTIEN, util/ListesGardees) : une liste VIDE ne remplace jamais une ancienne
     * liste pleine, même au premier plan (« Actualiser », compte rouvert) ; une liste réduite y reste acceptée.
     */
    fun <T> listeRecue(liste: List<T>?, miseAJourAutomatique: Boolean, ancienne: Int = 0): List<T>? = when {
        liste == null -> null
        liste.isEmpty() && ancienne > 0 -> null
        !miseAJourAutomatique -> liste
        liste.isEmpty() -> null
        effondree(liste.size, ancienne) -> null
        else -> liste
    }
}
