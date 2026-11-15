package com.example.besoplayer.util

import com.example.besoplayer.data.model.TmdbItem
import java.text.Normalizer
import kotlin.math.abs

/**
 * Lit le nom d'un fichier vidéo du téléphone pour en tirer un titre propre, l'année,
 * et la saison et l'épisode s'il s'agit d'une série.
 *
 * Anonymat : seuls le titre et l'année partent vers TMDB, jamais le nom complet du fichier.
 * Une vidéo personnelle (appareil photo, capture d'écran, messagerie) ou un nom sans aucun
 * repère de film (ni année, ni épisode, ni mention technique comme 1080p) ne part jamais.
 *
 * Réservé aux vidéos du téléphone : le nettoyage des titres IPTV (cleanTitle) sert aussi à
 * retrouver la progression de lecture et ne doit pas changer.
 */
object LocalMediaTitle {

    data class Parsed(
        val title: String,
        val year: Int?,
        val season: Int?,
        val episode: Int?,
        val isPersonalVideo: Boolean,
        val hasReleaseTag: Boolean
    ) {
        val isEpisode: Boolean get() = season != null

        /** Vrai seulement si le nom ressemble à un film ou à une série du commerce. */
        val canSearchOnline: Boolean
            get() = !isPersonalVideo && title.length >= 2 && (year != null || season != null || hasReleaseTag)

        /** « Eden (2025) », « The Office US S02 E05 », ou le nom de la vidéo personnelle. */
        fun displayTitle(): String = when {
            season != null -> buildString {
                append(title).append(" S").append(season.toString().padStart(2, '0'))
                if (episode != null) append(" E").append(episode.toString().padStart(2, '0'))
            }
            year != null -> "$title ($year)"
            else -> title
        }
    }

    private val VIDEO_EXTENSION =
        Regex("(?i)\\.(mp4|mkv|avi|mov|wmv|flv|ts|m3u8|m4v|3gp|webm|mpg|mpeg|vob|ogv|divx|asf|rm|rmvb)$")

    // Noms donnés par les appareils photo, les captures d'écran et les messageries
    private val PERSONAL_NAME = Regex(
        "(?i)^(" +
            "(vid|img|pxl|mov|mvi|dsc|dscn|dji|gopr|gh\\d\\d|gx\\d\\d)[ _-]?\\d" +
            "|screen[ _-]?record|enregistrement[ _-]d|capture[ _-]d" +
            "|whatsapp|signal[ _-]|telegram|snapchat|messenger|inshot|youcut|lv_\\d|video[ _-]?\\d" +
            ")"
    )

    // Nom fait seulement de chiffres et de séparateurs : 20240512_183000, 1699999999999
    private val ONLY_DIGITS = Regex("^[\\d _.()\\-]+$")

    private val SITE_PREFIX =
        Regex("(?i)^\\s*(www\\.)?[a-z0-9-]+\\.(com|net|org|to|cc|ws|tv|io|me|fr|co|cx|lol|ru|xyz|nl|be|ch)\\s*[-–_]+\\s*")
    // Crochet et accolade fermants toujours échappés : Android (moteur ICU) refuse « } » seul,
    // alors que le PC l'accepte, si bien que les tests unitaires ne voient pas l'erreur.
    private val BRACKETS = Regex("\\[[^\\]]*\\]|\\{[^}]*\\}")
    private val SEASON_EPISODE = Regex("(?i)\\bs(\\d{1,2}) ?e(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{2,3})\\b")
    private val YEAR = Regex("\\b(19\\d\\d|20\\d\\d)\\b")
    private val SPACES = Regex("\\s+")
    private val DASH_BETWEEN_SPACES = Regex("\\s+[-–]\\s+")
    private val MARKS = Regex("\\p{M}+")
    private val NOT_ALNUM = Regex("[^a-z0-9]+")

    // Mentions techniques qui ne figurent jamais dans un titre : le titre s'arrête avant.
    // Volontairement absents : « french », « hd », « web », « light »… qui existent dans de vrais titres.
    private val RELEASE_TAG = Regex(
        "(?i)\\b(" +
            "\\d{3,4}[pi]|4k|uhd|hdr10|10bit|" +
            "bluray|bdrip|brrip|bdremux|remux|dvdrip|hdrip|hdtv|webrip|web-dl|webdl|hdlight|mhd|" +
            "x264|x265|h264|h265|hevc|xvid|av1|" +
            "aac|ac3|eac3|ddp\\d?|dts|truehd|atmos|" +
            "multi|truefrench|subfrench|vff|vfq|vfi|vf\\d?|vostfr|" +
            "proper|repack" +
            ")\\b"
    )

    fun parse(fileName: String): Parsed {
        val base = VIDEO_EXTENSION.replace(fileName.substringAfterLast('/').trim(), "")

        if (PERSONAL_NAME.containsMatchIn(base) || ONLY_DIGITS.matches(base)) {
            return Parsed(tidy(base.replace('_', ' ')), null, null, null, isPersonalVideo = true, hasReleaseTag = false)
        }

        var s = SITE_PREFIX.replace(base, "")
        s = BRACKETS.replace(s, " ")
        s = s.replace('.', ' ').replace('_', ' ').replace('(', ' ').replace(')', ' ')
        s = SPACES.replace(DASH_BETWEEN_SPACES.replace(s, " "), " ").trim()

        val firstTag = RELEASE_TAG.findAll(s).firstOrNull { it.range.first > 0 }
        val hasTag = firstTag != null

        // Série : le titre s'arrête avant « S02E05 » ou « 2x05 »
        val episodeMatch = SEASON_EPISODE.find(s)
        if (episodeMatch != null && episodeMatch.range.first > 0) {
            val season = episodeMatch.groupValues[1].ifEmpty { episodeMatch.groupValues[3] }.toInt()
            val episode = episodeMatch.groupValues[2].ifEmpty { episodeMatch.groupValues[4] }.toInt()
            var head = s.substring(0, episodeMatch.range.first)
            val year = YEAR.findAll(head).lastOrNull { it.range.first > 0 }
            if (year != null) head = head.substring(0, year.range.first)
            return Parsed(tidy(head), year?.value?.toInt(), season, episode, isPersonalVideo = false, hasReleaseTag = hasTag)
        }

        // Film : l'année retenue est la dernière avant la première mention technique
        // (« Blade Runner 2049 2017 » donne le titre « Blade Runner 2049 » et l'année 2017)
        val limit = firstTag?.range?.first ?: s.length
        val year = YEAR.findAll(s).lastOrNull { it.range.first in 1 until limit }
        val cut = year?.range?.first ?: limit
        val title = tidy(s.substring(0, cut)).ifEmpty { tidy(s) }
        return Parsed(title, year?.value?.toInt(), null, null, isPersonalVideo = false, hasReleaseTag = hasTag)
    }

    /**
     * Le résultat TMDB qui correspond vraiment au fichier, ou rien.
     * Mieux vaut l'image tirée de la vidéo qu'une affiche d'un autre film.
     */
    fun pickBest(parsed: Parsed, results: List<TmdbItem>): TmdbItem? {
        val wanted = normalize(parsed.title)
        if (wanted.isEmpty()) return null
        return results.firstOrNull { r ->
            val names = listOfNotNull(r.title, r.name, r.originalTitle, r.originalName)
                .map { normalize(it) }
                .filter { it.isNotEmpty() }
            val exact = names.any { it == wanted }
            val close = names.any { isClose(it, wanted) }
            val resultYear = (r.releaseDate ?: r.firstAirDate)?.take(4)?.toIntOrNull()
            val yearMatches = parsed.year != null && resultYear != null && abs(resultYear - parsed.year) <= 1
            when {
                r.posterPath.isNullOrBlank() && r.overview.isNullOrBlank() -> false
                // Sans année (ou pour une série, dont l'année du fichier varie), seul le titre exact compte
                parsed.year == null || parsed.isEpisode -> exact
                else -> (exact || close) && yearMatches
            }
        }
    }

    /** Minuscules, sans accents ni ponctuation : « Le Comte de Monte-Cristo » devient « le comte de monte cristo ». */
    fun normalize(s: String): String =
        NOT_ALNUM.replace(
            MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
                .lowercase()
                .replace("&", " and "),
            " "
        ).trim()

    // Un titre contient l'autre mot pour mot, et le plus court en fait au moins 60 %
    private fun isClose(a: String, b: String): Boolean {
        val (short, long) = if (a.length <= b.length) a to b else b to a
        if (short.length < 3) return false
        return " $long ".contains(" $short ") && short.length * 10 >= long.length * 6
    }

    private fun tidy(s: String): String = SPACES.replace(s, " ").trim().trim('-', '–', ',', ' ')
}
