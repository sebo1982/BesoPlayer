package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.PlaylistItem

/**
 * Lecture des titres et classement des éléments de liste : film, série, épisode, chaîne.
 *
 * Sorti de PlayerViewModel le 16/11/2026, à l'identique : mêmes règles, mêmes résultats,
 * prouvé par comparaison avec l'ancien code sur des dizaines de milliers d'éléments.
 * Seule différence : les motifs de recherche sont préparés une seule fois, au lieu d'être
 * refabriqués à chaque appel (onze motifs par identifiant de progression, sur des listes
 * de milliers d'éléments).
 *
 * ATTENTION : cleanTitle, extractYear, parseSeriesName, parseSeasonNumber, parseEpisodeNumber
 * et getUniversalId fabriquent les identifiants de progression des films et des épisodes.
 * Changer leur résultat fait perdre la progression déjà enregistrée. TitresMediaTest les fige.
 *
 * Tout motif nouveau se vérifie aussi avec le moteur d'Android (ICU) : les tests sur PC ne
 * voient pas ses refus (plantage à l'ouverture du 15/11/2026).
 */
object TitresMedia {

    // --- Nettoyage d'un titre ---
    private val REGEX_COUNTRY_PREFIX = Regex("(?i)^\\s*[a-z]{2,3}\\s+")
    private val REGEX_NOISE_TAGS = Regex("(?i)\\b(1080p|720p|4k|uhd|fhd|hdlight|bluray|web-dl|webrip|hdtv|x264|x265|h264|h265|hevc|multi|french|truefrench|vostfr|subfrench|aac|dts|ac3|dd5\\.1|dvdrip|bdrip|repack)\\b")
    private val REGEX_SEASON_EP1 = Regex("(?i)s\\d+e\\d+.*")
    private val REGEX_SEASON_EP2 = Regex("(?i)\\d+x\\d+.*")
    private val REGEX_BRACKETS = Regex("\\[.*?]")
    private val REGEX_DOUBLE_SPACES = Regex("\\s+")
    private val REGEX_YEAR = Regex("\\b(19|20)\\d{2}\\b")
    private val REGEX_SERIES_NAME = Regex("(?i)(.+?)\\s*(?:s(\\d+)|(\\d+)x).*")

    // --- Saison et épisode (l'ordre des motifs compte : le premier trouvé gagne) ---
    private val SEASON_PATTERNS = listOf(
        Regex("(?i)\\bS(\\d{1,2})\\b"),
        Regex("(?i)\\bSaison\\s*(\\d{1,2})\\b"),
        Regex("(?i)\\bSeason\\s*(\\d{1,2})\\b"),
        Regex("(?i)\\b(\\d{1,2})x\\d+"),
        Regex("(?i)S(\\d{1,2})E\\d+")
    )
    private val EPISODE_PATTERNS = listOf(
        Regex("(?i)\\bE(\\d{1,3})\\b"),
        Regex("(?i)\\bEP(\\d{1,3})\\b"),
        Regex("(?i)\\bEpisode\\s*(\\d{1,3})\\b"),
        Regex("(?i)\\bÉpisode\\s*(\\d{1,3})\\b"),
        Regex("(?i)S\\d+E(\\d{1,3})"),
        Regex("(?i)\\d+x(\\d{1,3})\\b")
    )
    private val REGEX_SQUARE_BRACKETS = Regex("\\[.*?\\]")
    private val REGEX_PARENTHESES = Regex("\\(.*?\\)")
    private val REGEX_SHORT_NUMBER = Regex("\\b(\\d{1,3})\\b")

    /** Épisode d'un téléchargement, nommé « Série S01 E02 ». */
    private val REGEX_DOWNLOAD_EPISODE = Regex("(?i)S\\d{2} E\\d{2}")

    // --- Noms de chaînes pour le guide des programmes ---
    private val EPG_BRACKET_PREFIX = Regex("""^\[.*?\]\s*""")
    private val EPG_COUNTRY_PREFIX = Regex("""^[a-z]{2,3}\s*[:|\\-]\s*""")
    private val EPG_SPACES = Regex("""\s+""")
    private val EPG_SEPARATORS = Regex("""[:\-|]""")

    fun cleanTitle(title: String): String {
        var cleaned = title.replace(".", " ").replace("_", " ").replace("-", " ")

        // 1. Supprimer les préfixes de pays/langue courants (ex: FR -, EN -, etc)
        cleaned = REGEX_COUNTRY_PREFIX.replace(cleaned, "")

        // 2. Supprimer les tags de qualité et de langue courants (en une seule passe)
        cleaned = REGEX_NOISE_TAGS.replace(cleaned, "")

        // 3. Supprimer les informations de saison/épisode si présentes pour trouver la série
        cleaned = REGEX_SEASON_EP1.replace(cleaned, "")
        cleaned = REGEX_SEASON_EP2.replace(cleaned, "")

        // 4. Supprimer tout ce qui est entre crochets
        cleaned = REGEX_BRACKETS.replace(cleaned, "")

        // 5. Nettoyer les espaces doubles
        return REGEX_DOUBLE_SPACES.replace(cleaned, " ").trim()
    }

    fun extractYear(title: String): Int? {
        return REGEX_YEAR.findAll(title).lastOrNull()?.value?.toIntOrNull()
    }

    fun parseSeriesName(title: String): String {
        val cleaned = title.replace(".", " ").replace("_", " ")
        val match = REGEX_SERIES_NAME.find(cleaned)
        return if (match != null) match.groupValues[1].trim() else cleanTitle(title)
    }

    fun parseSeasonNumber(title: String, group: String? = null, id: String? = null): String? {
        // 1. Chercher dans le titre (priorité haute : « My Show S03E02 »)
        for (p in SEASON_PATTERNS) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            if (v != null) return v
        }

        // 2. Chercher dans le groupe (catégorie), ex : « Saison 3 »
        // Un groupe fait seulement de chiffres (identifiant Stalker) est ignoré
        if (group != null && !group.all { it.isDigit() }) {
            for (p in SEASON_PATTERNS) {
                val m = p.find(group)
                val v = m?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
                if (v != null) return v
            }
        }

        // 3. Chercher dans l'identifiant, seulement s'il est formé explicitement
        if (id != null) {
            if (id.contains("_season_") || id.contains("_saison_")) {
                val part = id.substringAfterLast("_season_").substringAfterLast("_saison_").substringBefore("_")
                // Identifiant qui finit par « _season_ » sans numéro : pas de saison, plutôt qu'une saison vide
                if (part.isNotEmpty() && part.all { it.isDigit() } && part.length <= 2) return part
            }
        }

        return null
    }

    /**
     * Calcule la clé numérique de tri d'une saison pour afficher les saisons dans l'ordre décroissant
     * (de la plus récente à la plus ancienne).
     */
    fun parseSeasonSortKey(item: PlaylistItem): Int {
        val fromProp = item.seasonNumber?.toIntOrNull()
        if (fromProp != null) return fromProp

        val fromParse = parseSeasonNumber(item.title, item.group, item.id)?.toIntOrNull()
        if (fromParse != null) return fromParse

        val fromId = item.id.substringAfterLast("_").toIntOrNull()
        if (fromId != null) return fromId

        val fromTitleDigits = item.title.filter { it.isDigit() }.toIntOrNull()
        if (fromTitleDigits != null) return fromTitleDigits

        return 0
    }

    fun parseEpisodeNumber(title: String): String = parseEpisodeNumberOuNull(title) ?: "1"

    /**
     * Numéro d'épisode lu dans le titre, ou null s'il n'y en a aucun (02/12/2026). parseEpisodeNumber répond alors
     * « 1 », ce qui convient au tri et à l'identifiant de progression, mais pas à Trakt : il rangerait la lecture
     * sur l'épisode 1. Mêmes règles que parseEpisodeNumber, sans le « 1 » par défaut.
     */
    fun parseEpisodeNumberOuNull(title: String): String? {
        for (p in EPISODE_PATTERNS) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            if (v != null) return v
        }

        // Repli : le dernier nombre du titre qui n'est pas une année ni un identifiant entre crochets ou parenthèses
        val cleanedTitle = title.replace(REGEX_SQUARE_BRACKETS, "").replace(REGEX_PARENTHESES, "")
        val allNumbers = REGEX_SHORT_NUMBER.findAll(cleanedTitle)
            .map { it.groupValues[1] }
            .filter { val n = it.toIntOrNull() ?: 0; n < 1900 || n > 2100 }
            .toList()

        if (allNumbers.isNotEmpty()) {
            return allNumbers.last()
        }

        return null
    }

    /**
     * Identifiant de progression, commun à tous les comptes et fournisseurs :
     * tmdb_movie_…, imdb_movie_…, tmdb_show_…_sN_eN, fingerprint_movie_…, fingerprint_series_…,
     * ou l'identifiant de l'élément pour le direct et la radio.
     */
    fun getUniversalId(item: PlaylistItem): String {
        val isEp = isEpisode(item)
        if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName).lowercase().replace(" ", "_")

            // 1. Numéro de saison : celui de l'élément s'il est valable (un ou deux chiffres), sinon lu dans le titre
            val seasonField = item.seasonNumber
            var sNumStr = if (!seasonField.isNullOrBlank() && seasonField.length <= 2 && seasonField.all { it.isDigit() }) {
                seasonField
            } else {
                null
            }

            if (sNumStr.isNullOrBlank()) {
                sNumStr = parseSeasonNumber(item.title, item.group, null)
            }

            val sNum = sNumStr?.trim()?.toIntOrNull()?.toString() ?: "1"

            // 2. Référence de série unique : l'identifiant numérique du fournisseur s'il existe (ex : « 38 »)
            var seriesRef = sName
            val seriesIdField = item.seriesId
            if (!seriesIdField.isNullOrBlank()) {
                val techId = seriesIdField.replace("info_", "").replace("series_", "").replace("episodes_", "").substringBefore("_")
                if (techId.all { it.isDigit() }) seriesRef = "id_$techId"
            }

            if (isEp) {
                val eNumRaw = parseEpisodeNumber(item.title)
                val eNum = eNumRaw.trim().toIntOrNull()?.toString() ?: eNumRaw.trim()

                if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0" && item.tmdbId != "N/A") {
                    return "tmdb_show_${item.tmdbId}_s${sNum}_e${eNum}"
                }

                return "fingerprint_series_${seriesRef}_s${sNum}_e${eNum}"
            } else {
                if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0" && item.tmdbId != "N/A") {
                    return "tmdb_show_${item.tmdbId}"
                }
                return "fingerprint_series_$seriesRef"
            }
        }

        if (isMovieItem(item)) {
            // Priorité aux identifiants officiels (TMDB, IMDB)
            if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") return "tmdb_movie_${item.tmdbId}"
            if (!item.imdbId.isNullOrBlank() && item.imdbId != "N/A") return "imdb_movie_${item.imdbId}"

            val name = cleanTitle(item.title).lowercase().replace(" ", "_")
            val year = extractYear(item.title)
            return if (year != null) "fingerprint_movie_${name}_$year" else "fingerprint_movie_$name"
        }

        return item.id // Par défaut pour le direct ou la radio
    }

    fun isTvChannel(item: PlaylistItem): Boolean {
        return !isMovieItem(item) && !isSeriesItem(item) && !item.id.startsWith("folder_") && !item.id.contains("_folder_") && !item.id.startsWith("radio_") && !item.isRadio
    }

    fun isMovieItem(item: PlaylistItem): Boolean {
        if (item.isMovie || item.id.startsWith("local_") || item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")) return true
        if (item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_") || item.id.contains("folder_m3u_series_cat_")) return false

        if (item.id.startsWith("download_")) {
            return !item.title.contains(REGEX_DOWNLOAD_EPISODE)
        }

        // Un épisode est traité comme un film (VOD) pour la lecture directe
        if (item.id.contains("_vod_") || item.id.startsWith("vod_") ||
            item.id.startsWith("tmdb_movie_") || item.id.contains("_ep_") ||
            item.id.contains("series_ep_")) return true

        val url = item.url.lowercase()
        if (url.contains("/movie/")) return true

        val g = item.group?.uppercase() ?: ""
        return g.contains("VOD") || g.contains("MOVIES") || g.contains("FILMS") || g.contains("CINEMA")
    }

    fun isSeriesItem(item: PlaylistItem): Boolean {
        // Un épisode n'est PAS une série au sens de l'interface (il n'ouvre pas la fiche de la série)
        if (item.id.contains("_ep_") || item.id.contains("series_ep_") || item.url.contains("/series/")) {
            // Sauf si c'est explicitement un dossier d'info
            if (!item.id.contains("folder_series_info_")) return false
        }

        if (item.id.startsWith("download_")) {
            return item.title.contains(REGEX_DOWNLOAD_EPISODE)
        }

        // Les dossiers de catégories ou de système ne sont PAS des séries
        if (item.id.contains("_cat_") || item.id.contains("_category_") || item.id.startsWith("folder_internal_category_") || item.url.startsWith("folder://account_root_")) {
            return false
        }

        if (item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_") || item.id.contains("_series_") ||
            item.id.contains("_season_") || item.id.startsWith("series_") ||
            item.id.startsWith("tmdb_show_")) return true

        val g = item.group?.uppercase() ?: ""
        return (g.contains("SERIES") || g.contains("SÉRIES")) && !g.contains("EPISODES") && !g.contains("SAISON")
    }

    fun isEpisode(item: PlaylistItem): Boolean {
        if (item.id.startsWith("folder_") || item.id.contains("_folder_")) return false

        val g = item.group?.uppercase() ?: ""
        return item.id.contains("_ep_") || item.id.contains("series_ep_") ||
               item.id.startsWith("stalker_series_") ||
               item.url.contains("/series/") ||
               item.title.contains(REGEX_DOWNLOAD_EPISODE) ||
               item.seriesTitle != null || !item.seriesId.isNullOrBlank() ||
               (g.contains("SERIES") || g.contains("SÉRIES"))
    }

    fun checkAdultKeywords(title: String?, group: String?): Boolean {
        val t = title?.uppercase() ?: ""
        val g = group?.uppercase() ?: ""
        return t.contains("ADULT") || t.contains("XXX") || t.contains("18+") ||
               g.contains("ADULT") || g.contains("XXX") || g.contains("18+")
    }

    /**
     * Titre affiché : « Série (2005) S01 E02 », « Film (1999) », « Eden (2025) » pour une vidéo du téléphone.
     * Une seule fois l'année, même si le nom de la série ou du film la porte déjà. L'historique garde le titre
     * mis en forme au lancement, et un épisode relancé depuis l'historique est remis en forme : le résultat doit
     * rester le même (TitresMediaTest.titreDejaMisEnFormeInchange).
     */
    fun getFormattedTitleForItem(item: PlaylistItem): String {
        val isEp = isEpisode(item)

        return if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName)
            val year = extractYear(item.title)

            // On ne fait confiance à item.seasonNumber que s'il est cohérent avec le titre
            // Sinon on préfère la lecture stricte du titre
            val detectedSNum = parseSeasonNumber(item.title, null, null)
            val sNumRaw = detectedSNum ?: item.seasonNumber ?: parseSeasonNumber(item.title, item.group, null)

            // Une saison vide passait le contrôle (vide = « que des chiffres ») puis plantait à la conversion :
            // elle prend maintenant la saison 1, comme toute saison illisible (22/11/2026)
            val sNum = if (sNumRaw != null && sNumRaw.isNotEmpty() && sNumRaw.length <= 2 && sNumRaw.all { it.isDigit() }) {
                sNumRaw.toInt().toString()
            } else {
                "1"
            }

            val eNum = parseEpisodeNumber(item.title).trim().toIntOrNull()?.toString() ?: "1"
            val sNumPad = sNum.padStart(2, '0')
            val eNumPad = eNum.padStart(2, '0')

            // L'année ne s'ajoute que si le nom de la série ne la contient pas déjà, comme pour les films
            // (22/11/2026 : « MobLand (2025) (2025) S02 E09 » sur le téléphone, le nom venant du fournisseur
            // avec son année). Le titre mis en forme ne sert à aucun identifiant de progression autrement que
            // par la saison et l'épisode, qui ne changent pas : TitresMediaEquivalenceTest le vérifie.
            if (year != null && !sName.contains(year.toString())) {
                "$sName ($year) S$sNumPad E$eNumPad"
            } else {
                "$sName S$sNumPad E$eNumPad"
            }
        } else if (item.id.startsWith("local_")) {
            // Vidéo du téléphone : « Eden (2025) » plutôt que le nom complet du fichier
            LocalMediaTitle.parse(item.title).displayTitle()
        } else if (isMovieItem(item)) {
            val name = cleanTitle(item.title)
            val year = extractYear(item.title)
            if (year != null && !name.contains(year.toString())) {
                "$name ($year)"
            } else {
                name
            }
        } else {
            item.title
        }
    }

    /** Nom de chaîne simplifié pour la rapprocher du guide des programmes. */
    fun normalizeNameForEpg(name: String): String {
        var n = name.lowercase().trim()
        n = n.replace(EPG_BRACKET_PREFIX, "")
        n = n.replace(EPG_COUNTRY_PREFIX, "")
        n = n.replace(EPG_SPACES, "").replace(EPG_SEPARATORS, "")
        return n
    }

    /** Identifiant chez le fournisseur, tiré de l'identifiant d'un dossier (« préfixe_compte_id »). */
    fun extractTechnicalId(id: String, prefix: String, accountId: Long?): String {
        var cleanId = id.substringAfter(prefix)
        if (accountId != null) {
            val accPrefix = "${accountId}_"
            if (cleanId.startsWith(accPrefix)) {
                cleanId = cleanId.substringAfter(accPrefix)
            }
        }

        // Pour les dossiers Xtream de type saison, l'identifiant est SERIESID_SNUM. On veut SERIESID.
        if (prefix.contains("season")) {
             return cleanId.substringBeforeLast("_")
        }

        // Pour les catégories Stalker de type info_ID_CAT, on garde tout
        return cleanId
    }
}
