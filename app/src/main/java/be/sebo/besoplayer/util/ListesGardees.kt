package be.sebo.besoplayer.util

/**
 * Listes gardées quand un serveur répond vide (lot listes-gardees, 1.0.18, 14/12/2026).
 *
 * Règle de SÉBASTIEN (14/12/2026 10:58) : « conserver une liste chargée précédemment malgré un nouveau retour vide sans
 * erreur. Cela permettrait de conserver les liens déjà chargés tant que le compte accepte la connexion. »
 *
 * Cas qui l'a fait naître (14/12/2026, compte Stalker « pure » sur l'émulateur) : le portail répondait « 200 OK » avec
 * un corps VIDE à chaque demande de liste (il ne reconnaissait plus la box : profil id 0, status 1). BesoPlayer prenait
 * ce vide pour « plus aucun dossier », l'écrivait par-dessus les dossiers du matin et le relisait pendant 24 h ;
 * « Actualiser » n'y changeait rien (il ne vidait que la mémoire de l'écran).
 *
 * Désormais, pour les dossiers et le contenu d'un dossier (copies gardées sur l'appareil par les comptes Stalker et
 * Xtream ; en mémoire pour Enigma, qui n'a pas de copie) :
 *  - une liste reçue non vide remplace l'ancienne, comme avant ;
 *  - une liste vide ne remplace jamais une liste pleine : l'ancienne reste affichée, avec un message qui le dit ;
 *  - une liste revenue vide est redemandée 30 min plus tard (avant : la copie vide servait 24 h) ;
 *  - une erreur (délai dépassé, page illisible, liste incomplète) laisse aussi l'ancienne copie intacte, et l'écran
 *    la montre avec la raison ;
 *  - « Actualiser » fait redemander toutes les copies du compte, sans rien effacer avant d'avoir mieux.
 * L'index de recherche suit util/EchecsListes (même jour : une liste vide n'y remplace plus une liste pleine, même par
 * « Actualiser »). Une copie vide écrite par une version d'avant ne sert plus : elle est redemandée.
 */
object ListesGardees {

    /** Attente avant de redemander une liste revenue vide. */
    const val NOUVEL_ESSAI_MS = 30L * 60 * 1000

    /** Durée pendant laquelle une copie gardée sert sans redemander au serveur (comme avant). */
    const val DUREE_COPIE_MS = 24L * 60 * 60 * 1000

    /** Durée du message posé sur l'écran quand une liste est gardée ou vide. */
    const val DUREE_MESSAGE_MS = 30_000L

    enum class Choix { NOUVELLE, ANCIENNE, VIDE }

    /** Que faire d'une liste reçue de [nouvelle] éléments, quand la copie gardée en a [ancienne] (0 : aucune). */
    fun choisir(nouvelle: Int, ancienne: Int): Choix = when {
        nouvelle > 0 -> Choix.NOUVELLE
        ancienne > 0 -> Choix.ANCIENNE
        else -> Choix.VIDE
    }

    /**
     * Une copie gardée sert-elle sans redemander au serveur ? Oui si elle a moins de 24 h (comme avant) et qu'elle a été
     * écrite après le dernier « Actualiser » du compte ([actualiseLe], 0 : jamais).
     */
    fun copieFraiche(modifieeLe: Long, maintenant: Long, actualiseLe: Long = 0L): Boolean =
        modifieeLe > actualiseLe && maintenant - modifieeLe < DUREE_COPIE_MS

    /** Redemander une liste revenue vide ? 30 min après ([dernierVide], null : jamais vide), ou si l'horloge a reculé. */
    fun peutRedemander(dernierVide: Long?, maintenant: Long): Boolean =
        dernierVide == null || maintenant - dernierVide >= NOUVEL_ESSAI_MS || maintenant < dernierVide

    /**
     * Réponses vides et « Actualiser » notés par un dépôt de comptes, en mémoire : une réouverture de l'appli redemande
     * une fois. [copie] : nom de la copie gardée ; [compte] : clé du compte (portail + MAC, serveur + identifiant).
     */
    class Registre {
        private val vides = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
        private val actualises = java.util.concurrent.ConcurrentHashMap<String, Long>()

        fun noterVide(copie: String, compte: String, instant: Long) { vides[copie] = compte to instant }
        fun oublierVide(copie: String) { vides.remove(copie) }
        fun dernierVide(copie: String): Long? = vides[copie]?.second
        fun actualiseLe(compte: String): Long = actualises[compte] ?: 0L

        /** « Actualiser » : les copies du compte écrites avant [instant] ne servent plus sans redemander. */
        fun actualiser(compte: String, instant: Long) {
            actualises[compte] = instant
            vides.entries.removeIf { it.value.first == compte }
        }
    }

    /**
     * Ce qu'une lecture donne : la liste à montrer ; [gardeeDu] = date de l'ancienne copie quand c'est elle qui est
     * montrée ; [erreur] = l'erreur du serveur quand l'ancienne copie la remplace.
     */
    data class Lecture<T>(val liste: List<T>, val gardeeDu: Long? = null, val erreur: Exception? = null)

    /**
     * Lit une liste en appliquant la règle. [telecharger] lève une exception en cas d'erreur : la copie reste alors
     * intacte ; l'exception remonte, sauf si [garderAncienne] et qu'une ancienne copie pleine existe (elle est rendue
     * avec l'erreur). [garderAncienne] faux (index de recherche) : une réponse vide rend une liste vide, sans toucher à
     * la copie, pour qu'util/EchecsListes compte le refus.
     */
    suspend fun <T> lire(
        copie: String,
        compte: String,
        registre: Registre,
        garderAncienne: Boolean,
        dateCopie: () -> Long?,
        lireCopie: () -> List<T>?,
        telecharger: suspend () -> List<T>,
        enregistrer: (List<T>) -> Unit,
        maintenant: () -> Long = { System.currentTimeMillis() }
    ): Lecture<T> {
        val t = maintenant()
        val date = dateCopie()
        // 1. Copie de moins de 24 h, écrite après le dernier « Actualiser » : elle sert, sauf si elle est vide
        if (date != null && copieFraiche(date, t, registre.actualiseLe(compte))) {
            val gardee = lireCopie()
            if (!gardee.isNullOrEmpty()) return Lecture(gardee)
        }
        // 2. Revenue vide il y a moins de 30 min : pas de nouvelle demande
        if (!peutRedemander(registre.dernierVide(copie), t)) {
            val ancienne = if (garderAncienne && date != null) lireCopie().orEmpty() else emptyList()
            return if (ancienne.isNotEmpty()) Lecture(ancienne, date) else Lecture(emptyList())
        }
        // 3. Demande au serveur
        val nouvelle = try {
            telecharger()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || !garderAncienne || date == null) throw e
            val ancienne = lireCopie().orEmpty()
            if (ancienne.isEmpty()) throw e
            return Lecture(ancienne, date, e)
        }
        val ancienne = if (nouvelle.isEmpty() && date != null) lireCopie().orEmpty() else emptyList()
        return when (choisir(nouvelle.size, ancienne.size)) {
            Choix.NOUVELLE -> {
                enregistrer(nouvelle)
                registre.oublierVide(copie)
                Lecture(nouvelle)
            }
            Choix.ANCIENNE -> {
                registre.noterVide(copie, compte, t)
                if (garderAncienne) Lecture(ancienne, date) else Lecture(emptyList())
            }
            Choix.VIDE -> {
                registre.noterVide(copie, compte, t)
                Lecture(emptyList())
            }
        }
    }

    /** Ce qui est gardé, pour le message : son nom au pluriel, « aucun … », et l'accord de « gardés ». */
    enum class Quoi(val pluriel: String, val aucun: String, val feminin: Boolean) {
        DOSSIERS("dossiers", "aucun dossier", false),
        TITRES("titres", "aucun titre", false),
        CHAINES("chaînes", "aucune chaîne", true),
        FILMS("films", "aucun film", false),
        SERIES("séries", "aucune série", true)
    }

    /** Ce qu'une liste d'un type contient : chaînes, films, séries. */
    fun quoiPourType(type: String): Quoi = when (type) {
        "live", "itv" -> Quoi.CHAINES
        "vod" -> Quoi.FILMS
        "series" -> Quoi.SERIES
        else -> Quoi.TITRES
    }

    /**
     * Message de l'écran, sans adresse ni identifiant. [gardeeDu] : date de la copie montrée (null : rien de gardé) ;
     * [cause] : ce que le serveur a dit (« Le portail ne reconnaît pas cette box », « Le serveur ne répond pas… »), null
     * si rien de particulier.
     *  « [pure] Le portail ne reconnaît pas cette box : dossiers du 14/12 à 09:30 gardés »
     *  « [pure] Réponse vide du serveur : dossiers du 14/12 à 09:30 gardés »
     *  « [pure] Le portail ne reconnaît pas cette box : aucun dossier reçu »
     *  « [pure] Aucun dossier reçu du serveur »
     */
    fun message(
        compte: String,
        quoi: Quoi,
        gardeeDu: Long?,
        cause: String?,
        fuseau: java.util.TimeZone = java.util.TimeZone.getDefault()
    ): String {
        val debut = "[$compte] "
        val raison = cause?.trim()?.removeSuffix(".")?.trim()?.takeIf { it.isNotEmpty() }
        val recu = if (quoi.feminin) "reçue" else "reçu"
        return if (gardeeDu != null) {
            val format = java.text.SimpleDateFormat("dd/MM 'à' HH:mm", java.util.Locale.FRANCE).apply { timeZone = fuseau }
            val garde = "${quoi.pluriel} du ${format.format(java.util.Date(gardeeDu))} ${if (quoi.feminin) "gardées" else "gardés"}"
            debut + (raison ?: "Réponse vide du serveur") + " : " + garde
        } else if (raison != null) {
            "$debut$raison : ${quoi.aucun} $recu"
        } else {
            "$debut${quoi.aucun.replaceFirstChar { it.uppercase() }} $recu du serveur"
        }
    }
}
