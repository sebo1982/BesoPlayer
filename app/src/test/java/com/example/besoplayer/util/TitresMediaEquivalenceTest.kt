package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * PROVISOIRE (16/11/2026) : TitresMedia doit donner exactement les mêmes résultats que l'ancien
 * code de PlayerViewModel (AncienTitresTemoin), y compris les mêmes plantages. À retirer après la preuve.
 * Deux différences voulues depuis le 22/11/2026, et seulement elles : voir sansAnneeEnDouble et ancienTitre.
 */
class TitresMediaEquivalenceTest {

    private val titres = listOf(
        "", " ", "S01", "s1e1", "E05", "Episode 12", "Épisode 3", "EP7", "Saison 10", "Season 2", "1x01", "10x100",
        "Show.Name.S01E01.1080p.WEB-DL.x264", "FR - Le Parrain 1972 1080p", "Les Évadés (1994)", "Le Bureau des légendes S05E10",
        "The Office 3x05", "Dune (2021) [MULTI]", "Dune: Part Two 2024 4K HDR", "Blade Runner 2049 (2017)", "1917", "2012",
        "24 S01E01", "9-1-1 S05E02", "1883 S01E01", "Star.Wars.Episode.IV.1977.BluRay.x264", "Friends.S10E17-E18",
        "Mr. Robot S04E13 [FRENCH]", "Dark (2017) S03 E08", "Chernobyl E05", "Rome EP 2", "Fargo Season 3",
        "Season 3 Episode 4", "Les Experts - Saison 12 - Épisode 3", "[VIP] FR: Canal+ Sport", "UK: BBC One HD",
        "|FR| TF1 FHD", "FR| France 2", "DE - Das Erste", "TF1", "Arte HD", "BeIN Sports 1",
        "Eden.2025.Multi.Vf2.WEBRIP-Wawacity.irish.mp4", "VID_20240101_123456.mp4", "XXX Adult Channel", "18+ Hot", "Adulte",
        "Movie 2020 2021", "Part 7 (1080) 2019", "Kaamelott Livre I Episode 100", "One Piece E1084", "Naruto 220",
        "The 100 S07E16", "Saison 1", "S1", "S 1 E 2", "s02e03", "Breaking Bad S01E02", "Breaking Bad S01 E02", "Lost 2x05",
        "Lost.S01E01.Pilot.Part.1", "Avatar (2009) [1080p] [MULTI]", "L'Odyssée de Pi 2012", "Spider-Man: No Way Home 2021",
        "Ça 2017", "Été 85 (2020)", "Show_name_s02e03", "[4K] Planet Earth II E01", "Doctor Who (2005) S13E06 [x265]",
        "ABC News", "NBA TV", "M6", "W9", "C8 HD", "RMC Découverte", "Club Dorothée S1985E01", "Série S100 E1000",
        "   Les Simpson   S35E01   ", "La.Casa.De.Papel.S05E10.MULTi.1080p", "Title [ID 1234] 45", "Film (123) 456",
        "Ep 3", "e3", "EPISODE3", "S3", "s03", "Season3Episode4", "FR: Season 12", "x264", "2024x2025", "S99E999"
    )
    private val groupes = listOf(
        null, "", "VOD FR", "MOVIES", "Films", "CINEMA 4K", "SERIES", "SÉRIES FR", "Series | Episodes", "Saison 3",
        "Season 2", "123", "Sport", "ADULT", "xxx", "Kids", "FR | Généraliste", "S01", "séries saison 2", "vod series"
    )
    private val ids = listOf(
        null, null, null, "local_1", "local_abc", "download_1", "download_s1", "xt_vod_12", "vod_5", "tmdb_movie_1",
        "acc_ep_3", "series_ep_4", "folder_series_info_9", "folder_m3u_series_name_x", "folder_m3u_series_cat_y",
        "x_cat_1", "x_category_2", "folder_internal_category_3", "x_series_7", "series_88_season_2",
        "series_88_saison_12_x", "series_88_season_123", "stalker_series_5", "tmdb_show_7", "radio_1", "folder_x",
        "a_folder_b", "m3u_1_abc", "info_38_12", "fingerprint_x", "folder_xtream_season_12_345_2"
    )
    private val urls = listOf(
        "http://h/live/u/p/1.ts", "http://h/movie/u/p/2.mkv", "http://h/series/u/p/3.mkv", "http://h/MOVIE/x.mp4",
        "content://media/1", "file:///sdcard/a.mp4", "/storage/a.mp4", "folder://account_root_1", "folder://x", "rtmp://h/live"
    )
    private val titresSerie = listOf(null, null, null, "Breaking Bad", "FR - Lost.2004", "Les Experts", "", "Doctor.Who_S01")
    private val idsSerie = listOf(null, null, null, "38", "info_38_12", "series_12", "episodes_7_2", "abc", "", "info_")
    private val saisons = listOf(null, null, null, "2", "02", "123", "x", " ", "", "0", "1 ")
    private val tmdbs = listOf(null, null, null, "0", "N/A", "", "1396")
    private val imdbs = listOf(null, null, "N/A", "tt0903747", "")
    private val prefixes = listOf("folder_series_info_", "folder_xtream_season_", "series_", "vod_", "", "zzz")
    private val comptes = listOf(null, 1L, 12L, 88L)

    private var comparaisons = 0
    private val plantagesCommuns = mutableMapOf<String, Int>()

    private fun <T> memes(quoi: String, contexte: () -> String, ancien: () -> T, nouveau: () -> T) {
        val a = runCatching(ancien)
        val n = runCatching(nouveau)
        comparaisons++
        assertEquals("$quoi : ${contexte()}", a.getOrNull(), n.getOrNull())
        assertEquals("$quoi (plantage) : ${contexte()}", a.exceptionOrNull()?.javaClass, n.exceptionOrNull()?.javaClass)
        a.exceptionOrNull()?.let { e ->
            val cle = "$quoi : ${e.javaClass.simpleName}"
            plantagesCommuns[cle] = (plantagesCommuns[cle] ?: 0) + 1
        }
    }

    /**
     * Seule différence voulue avec l'ancien code (22/11/2026) : pour une série, l'année n'est plus ajoutée
     * quand le nom la contient déjà (« MobLand (2025) (2025) S02 E09 » devient « MobLand (2025) S02 E09 »).
     * Ramène le titre de l'ancien code à cette règle ; tout le reste doit rester identique.
     */
    private val finSerie = Regex("^(.*) \\(((?:19|20)\\d{2})\\) (S\\d+ E\\d+)$")

    private fun sansAnneeEnDouble(ancien: String, item: PlaylistItem): String {
        if (!(AncienTitresTemoin.isSeriesItem(item) || AncienTitresTemoin.isEpisode(item))) return ancien
        val m = finSerie.matchEntire(ancien) ?: return ancien
        val (nom, annee, saisonEpisode) = m.destructured
        // L'année de la fin est bien celle que l'ancien code a ajoutée, et le nom la porte déjà
        if (AncienTitresTemoin.extractYear(item.title)?.toString() != annee || !nom.contains(annee)) return ancien
        return "$nom $saisonEpisode"
    }

    /** Ce que fait PlayerViewModel.startPlayback avant d'enregistrer la progression et l'historique. */
    private fun lancement(item: PlaylistItem, miseEnForme: (PlaylistItem) -> String): PlaylistItem {
        if (item.id.startsWith("folder_") || !(TitresMedia.isSeriesItem(item) || TitresMedia.isMovieItem(item))) return item
        var e = item.copy(title = miseEnForme(item))
        if (TitresMedia.isSeriesItem(item) || TitresMedia.isEpisode(item)) {
            if (e.seriesTitle.isNullOrBlank()) e = e.copy(seriesTitle = TitresMedia.parseSeriesName(item.title))
            if (e.seasonNumber.isNullOrBlank()) e = e.copy(seasonNumber = TitresMedia.parseSeasonNumber(item.title, item.group, item.id))
        }
        return e
    }

    /**
     * Deuxième différence voulue (22/11/2026) : une saison vide faisait planter l'ancien code à la mise en forme
     * (« vide » passait le contrôle « que des chiffres »). Elle compte maintenant comme illisible, exactement comme
     * une saison faite d'espaces : l'ancien code reçoit donc « " " » à la place de « "" ».
     */
    private fun ancienTitre(item: PlaylistItem): String =
        AncienTitresTemoin.getFormattedTitleForItem(if (item.seasonNumber == "") item.copy(seasonNumber = " ") else item)

    private fun comparerElement(item: PlaylistItem) {
        val ctx = { item.toString() }
        memes("getUniversalId", ctx, { AncienTitresTemoin.getUniversalId(item) }, { TitresMedia.getUniversalId(item) })
        memes("isMovieItem", ctx, { AncienTitresTemoin.isMovieItem(item) }, { TitresMedia.isMovieItem(item) })
        memes("isSeriesItem", ctx, { AncienTitresTemoin.isSeriesItem(item) }, { TitresMedia.isSeriesItem(item) })
        memes("isEpisode", ctx, { AncienTitresTemoin.isEpisode(item) }, { TitresMedia.isEpisode(item) })
        memes("isTvChannel", ctx, { AncienTitresTemoin.isTvChannel(item) }, { TitresMedia.isTvChannel(item) })
        memes("getFormattedTitleForItem", ctx,
            { sansAnneeEnDouble(ancienTitre(item), item) },
            { TitresMedia.getFormattedTitleForItem(item) })

        // La progression ne doit rien perdre : au lancement, le titre est remplacé par le titre mis en forme avant
        // le calcul de l'identifiant ; l'historique garde ce titre, et une relance le remet en forme.
        val ancienFmt = { i: PlaylistItem -> ancienTitre(i) }
        val nouveauFmt = TitresMedia::getFormattedTitleForItem
        memes("progression au lancement", ctx,
            { TitresMedia.getUniversalId(lancement(item, ancienFmt)) },
            { TitresMedia.getUniversalId(lancement(item, nouveauFmt)) })
        memes("progression, relance d'un épisode déjà dans l'historique", ctx,
            { TitresMedia.getUniversalId(lancement(lancement(item, ancienFmt), ancienFmt)) },
            { TitresMedia.getUniversalId(lancement(lancement(item, ancienFmt), nouveauFmt)) })
        memes("progression, relance après la correction", ctx,
            { TitresMedia.getUniversalId(lancement(lancement(item, ancienFmt), ancienFmt)) },
            { TitresMedia.getUniversalId(lancement(lancement(item, nouveauFmt), nouveauFmt)) })
    }

    @Test
    fun memesResultatsQueLAncienCode() {
        // 1) Chaque titre, seul et avec chaque groupe
        for (t in titres) {
            val ctx = { "titre « $t »" }
            memes("cleanTitle", ctx, { AncienTitresTemoin.cleanTitle(t) }, { TitresMedia.cleanTitle(t) })
            memes("extractYear", ctx, { AncienTitresTemoin.extractYear(t) }, { TitresMedia.extractYear(t) })
            memes("parseSeriesName", ctx, { AncienTitresTemoin.parseSeriesName(t) }, { TitresMedia.parseSeriesName(t) })
            memes("parseEpisodeNumber", ctx, { AncienTitresTemoin.parseEpisodeNumber(t) }, { TitresMedia.parseEpisodeNumber(t) })
            memes("normalizeNameForEpg", ctx, { AncienTitresTemoin.normalizeNameForEpg(t) }, { TitresMedia.normalizeNameForEpg(t) })
            for (g in groupes) {
                val ctx2 = { "titre « $t », groupe « $g »" }
                memes("checkAdultKeywords", ctx2, { AncienTitresTemoin.checkAdultKeywords(t, g) }, { TitresMedia.checkAdultKeywords(t, g) })
                for (i in ids) {
                    val ctx3 = { "titre « $t », groupe « $g », id « $i »" }
                    memes("parseSeasonNumber", ctx3, { AncienTitresTemoin.parseSeasonNumber(t, g, i) }, { TitresMedia.parseSeasonNumber(t, g, i) })
                }
            }
            memes("checkAdultKeywords", ctx, { AncienTitresTemoin.checkAdultKeywords(null, null) }, { TitresMedia.checkAdultKeywords(null, null) })
        }

        // 2) Identifiants techniques
        for (i in ids.filterNotNull()) for (p in prefixes) for (c in comptes) {
            val ctx = { "id « $i », préfixe « $p », compte $c" }
            memes("extractTechnicalId", ctx, { AncienTitresTemoin.extractTechnicalId(i, p, c) }, { TitresMedia.extractTechnicalId(i, p, c) })
        }

        // 3) Éléments complets : chaque titre avec chaque identifiant, puis 40 000 tirés au hasard (graine fixe)
        for (t in titres) for (i in ids) for (u in listOf(urls[0], urls[2])) {
            comparerElement(PlaylistItem(title = t, url = u, id = i ?: u))
        }
        val alea = Random(20261116)
        fun <T> tire(l: List<T>): T = l[alea.nextInt(l.size)]
        repeat(40_000) {
            val u = tire(urls)
            comparerElement(
                PlaylistItem(
                    title = tire(titres), url = u, group = tire(groupes), id = tire(ids) ?: u,
                    isMovie = alea.nextInt(8) == 0, isRadio = alea.nextInt(12) == 0,
                    seriesTitle = tire(titresSerie), seriesId = tire(idsSerie), seasonNumber = tire(saisons),
                    tmdbId = tire(tmdbs), imdbId = tire(imdbs)
                )
            )
        }

        println("Comparaisons identiques : $comparaisons")
        println("Plantages communs à l'ancien et au nouveau code : $plantagesCommuns")
        assertTrue(comparaisons > 250_000)
    }
}
