package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem

/**
 * PROVISOIRE (16/11/2026) : copie exacte de l'ancien code de PlayerViewModel, lignes 1035, 1748 à 1913, 2044, 2686, 4954 et 6134.
 * Sert seulement de témoin pour prouver que TitresMedia donne les mêmes résultats. À retirer après la preuve.
 */
object AncienTitresTemoin {
    private val REGEX_COUNTRY_PREFIX = Regex("(?i)^\\s*[a-z]{2,3}\\s+")
    private val REGEX_NOISE_TAGS = Regex("(?i)\\b(1080p|720p|4k|uhd|fhd|hdlight|bluray|web-dl|webrip|hdtv|x264|x265|h264|h265|hevc|multi|french|truefrench|vostfr|subfrench|aac|dts|ac3|dd5\\.1|dvdrip|bdrip|repack)\\b")
    private val REGEX_SEASON_EP1 = Regex("(?i)s\\d+e\\d+.*")
    private val REGEX_SEASON_EP2 = Regex("(?i)\\d+x\\d+.*")
    private val REGEX_BRACKETS = Regex("\\[.*?]")
    private val REGEX_DOUBLE_SPACES = Regex("\\s+")
    private val REGEX_YEAR = Regex("\\b(19|20)\\d{2}\\b")
    private val REGEX_SERIES_NAME = Regex("(?i)(.+?)\\s*(?:s(\\d+)|(\\d+)x).*")

    fun cleanTitle(title: String): String {
        var cleaned = title.replace(".", " ").replace("_", " ").replace("-", " ")

        // 1. Supprimer les préfixes de pays/langue courants (ex: FR -, EN -, etc)
        cleaned = REGEX_COUNTRY_PREFIX.replace(cleaned, "")

        // 2. Supprimer les tags de qualité et de langue courants (compilé en une seule passe)
        cleaned = REGEX_NOISE_TAGS.replace(cleaned, "")

        // 3. Supprimer les informations de saison/épisode si présentes pour trouver la série
        cleaned = REGEX_SEASON_EP1.replace(cleaned, "")
        cleaned = REGEX_SEASON_EP2.replace(cleaned, "")

        // 4. Supprimer tout ce qui est entre crochets ou parenthèses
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
        // Liste de motifs stricts pour éviter de capturer des IDs techniques
        val sPatterns = listOf(
            Regex("(?i)\\bS(\\d{1,2})\\b"),
            Regex("(?i)\\bSaison\\s*(\\d{1,2})\\b"),
            Regex("(?i)\\bSeason\\s*(\\d{1,2})\\b"),
            Regex("(?i)\\b(\\d{1,2})x\\d+"),
            Regex("(?i)S(\\d{1,2})E\\d+")
        )
        
        // 1. Chercher dans le titre (Priorité haute : "My Show S03E02")
        for (p in sPatterns) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it?.isNotBlank() == true }
            if (v != null) return v
        }

        // 2. Chercher dans le groupe (catégorie) (ex: "Saison 3")
        // On n'accepte QUE les motifs avec préfixe dans le groupe pour Stalker
        if (group != null && !group.all { it.isDigit() }) {
            for (p in sPatterns) {
                val m = p.find(group)
                val v = m?.groupValues?.drop(1)?.firstOrNull { it?.isNotBlank() == true }
                if (v != null) return v
            }
        }

        // 3. Chercher dans l'ID uniquement si formaté explicitement
        if (id != null) {
            if (id.contains("_season_") || id.contains("_saison_")) {
                val part = id.substringAfterLast("_season_").substringAfterLast("_saison_").substringBefore("_")
                if (part.all { it.isDigit() } && part.length <= 2) return part
            }
        }

        return null
    }

    fun parseEpisodeNumber(title: String): String {
        val ePatterns = listOf(
            Regex("(?i)\\bE(\\d{1,3})\\b"),
            Regex("(?i)\\bEP(\\d{1,3})\\b"),
            Regex("(?i)\\bEpisode\\s*(\\d{1,3})\\b"),
            Regex("(?i)\\bÉpisode\\s*(\\d{1,3})\\b"),
            Regex("(?i)S\\d+E(\\d{1,3})"),
            Regex("(?i)\\d+x(\\d{1,3})\\b")
        )
        
        for (p in ePatterns) {
            val m = p.find(title)
            val v = m?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
            if (v != null) return v
        }
        
        // Fallback: On cherche le dernier nombre dans le titre qui n'est pas une année et pas un ID entre crochets
        val cleanedTitle = title.replace(Regex("\\[.*?\\]"), "").replace(Regex("\\(.*?\\)"), "")
        val allNumbers = Regex("\\b(\\d{1,3})\\b").findAll(cleanedTitle)
            .map { it.groupValues[1] }
            .filter { val n = it.toIntOrNull() ?: 0; n < 1900 || n > 2100 }
            .toList()
            
        if (allNumbers.isNotEmpty()) {
            return allNumbers.last()
        }
        
        return "1"
    }

    fun getUniversalId(item: PlaylistItem): String {
        val isEp = isEpisode(item)
        if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName).lowercase().replace(" ", "_")
            
            // 1. Détermination stricte du numéro de saison
            // Priorité : seasonNumber passé par le ViewModel, puis parsing du titre
            var sNumStr = if (!item.seasonNumber.isNullOrBlank() && item.seasonNumber!!.length <= 2 && item.seasonNumber!!.all { it.isDigit() }) {
                item.seasonNumber
            } else {
                null
            }
            
            if (sNumStr.isNullOrBlank()) {
                sNumStr = parseSeasonNumber(item.title, item.group, null)
            }
            
            val sNum = sNumStr?.trim()?.toIntOrNull()?.toString() ?: "1"

            // 2. Référence de série unique
            // On extrait l'ID numérique MAG s'il existe dans seriesId ou id (ex: "38")
            var seriesRef = sName
            if (!item.seriesId.isNullOrBlank()) {
                val techId = item.seriesId!!.replace("info_", "").replace("series_", "").replace("episodes_", "").substringBefore("_")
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
            // Priorité aux IDs officiels (TMDB/IMDB)
            if (!item.tmdbId.isNullOrBlank() && item.tmdbId != "0") return "tmdb_movie_${item.tmdbId}"
            if (!item.imdbId.isNullOrBlank() && item.imdbId != "N/A") return "imdb_movie_${item.imdbId}"

            val name = cleanTitle(item.title).lowercase().replace(" ", "_")
            val year = extractYear(item.title)
            return if (year != null) "fingerprint_movie_${name}_$year" else "fingerprint_movie_$name"
        }

        return item.id // Par défaut pour le Live ou Radio
    }

    fun isTvChannel(item: PlaylistItem): Boolean {
        return !isMovieItem(item) && !isSeriesItem(item) && !item.id.startsWith("folder_") && !item.id.contains("_folder_") && !item.id.startsWith("radio_") && !item.isRadio
    }

    fun isMovieItem(item: PlaylistItem): Boolean {
        if (item.isMovie || item.id.startsWith("local_") || item.url.startsWith("content://") || item.url.startsWith("file://") || item.url.startsWith("/")) return true
        if (item.id.contains("folder_series_info_") || item.id.contains("folder_m3u_series_name_") || item.id.contains("folder_m3u_series_cat_")) return false

        if (item.id.startsWith("download_")) {
            return !item.title.contains(Regex("(?i)S\\d{2} E\\d{2}"))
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
        // Un épisode n'est PAS un "SeriesItem" au sens de l'UI (il ne doit pas ouvrir un overlay de détail)
        if (item.id.contains("_ep_") || item.id.contains("series_ep_") || item.url.contains("/series/")) {
            // Sauf si c'est explicitement un dossier d'info
            if (!item.id.contains("folder_series_info_")) return false
        }

        if (item.id.startsWith("download_")) {
            return item.title.contains(Regex("(?i)S\\d{2} E\\d{2}"))
        }

        // Les dossiers de catégories ou de système ne sont PAS des items de série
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
               item.title.contains(Regex("(?i)S\\d{2} E\\d{2}")) ||
               item.seriesTitle != null || !item.seriesId.isNullOrBlank() ||
               (g.contains("SERIES") || g.contains("SÉRIES"))
    }

    fun checkAdultKeywords(title: String?, group: String?): Boolean {
        val t = title?.uppercase() ?: ""
        val g = group?.uppercase() ?: ""
        return t.contains("ADULT") || t.contains("XXX") || t.contains("18+") ||
               g.contains("ADULT") || g.contains("XXX") || g.contains("18+")
    }

    fun extractTechnicalId(id: String, prefix: String, accountId: Long?): String {
        var cleanId = id.substringAfter(prefix)
        if (accountId != null) {
            val accPrefix = "${accountId}_"
            if (cleanId.startsWith(accPrefix)) {
                cleanId = cleanId.substringAfter(accPrefix)
            }
        }
        
        // Pour les dossiers Xtream de type saison, l'ID est SERIESID_SNUM. On veut SERIESID.
        if (prefix.contains("season")) {
             return cleanId.substringBeforeLast("_")
        }
        
        // Pour les catégories Stalker de type info_ID_CAT, on garde tout
        return cleanId
    }

    fun getFormattedTitleForItem(item: PlaylistItem): String {
        val isEp = isEpisode(item)

        return if (isSeriesItem(item) || isEp) {
            val sRawName = item.seriesTitle ?: parseSeriesName(item.title)
            val sName = cleanTitle(sRawName)
            val year = extractYear(item.title)
            
            // On ne fait confiance à item.seasonNumber que s'il est cohérent avec le titre
            // Sinon on préfère le parsing strict du titre
            val detectedSNum = parseSeasonNumber(item.title, null, null)
            val sNumRaw = detectedSNum ?: item.seasonNumber ?: parseSeasonNumber(item.title, item.group, null)
            
            val sNum = if (sNumRaw != null && sNumRaw.length <= 2 && sNumRaw.all { it.isDigit() }) {
                sNumRaw.toInt().toString()
            } else {
                "1"
            }
            
            val eNum = parseEpisodeNumber(item.title).trim().toIntOrNull()?.toString() ?: "1"
            val sNumPad = sNum.padStart(2, '0')
            val eNumPad = eNum.padStart(2, '0')

            if (year != null) {
                "$sName ($year) S$sNumPad E$eNumPad"
            } else {
                "$sName S$sNumPad E$eNumPad"
            }
        } else if (item.id.startsWith("local_")) {
            // Vidéo du téléphone : « Eden (2025) » plutôt que le nom complet du fichier
            com.example.besoplayer.util.LocalMediaTitle.parse(item.title).displayTitle()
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

    fun normalizeNameForEpg(name: String): String {
        var n = name.lowercase().trim()
        n = n.replace(Regex("""^\[.*?\]\s*"""), "")
        n = n.replace(Regex("""^[a-z]{2,3}\s*[:|\\-]\s*"""), "")
        n = n.replace(Regex("""\s+"""), "").replace(Regex("""[:\-|]"""), "")
        return n
    }

}
