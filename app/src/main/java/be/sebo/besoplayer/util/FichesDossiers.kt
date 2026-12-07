package be.sebo.besoplayer.util

/**
 * Affiche et bulle des dossiers épinglés de l'accueil de la télé (Sébastien, 07/12/2026 14:20 : « mettre l'image sur
 * les dossiers ajoutés à l'écran d'accueil avec la bulle comme sur les films/tendances » ; repris le 07/12 22:29).
 *
 * Un dossier épinglé ne garde que son numéro, son nom, son écran, sa catégorie et son compte (PinnedFolder). Seul un
 * dossier qui EST une œuvre a une affiche et un résumé : une série (Xtream, Stalker, Enigma « folder_series_info_ »,
 * listes M3U « folder_m3u_series_name_ »). Les dossiers de chaînes, de radios, de catégories et de saisons gardent leur
 * icône : ils n'ont pas d'affiche à montrer.
 *
 * L'affiche et le résumé viennent de la liste du compte (index de recherche), sinon de TheMovieDB
 * (PlayerViewModel.preparerFichesDossiers). Le téléphone n'en change pas.
 */
object FichesDossiers {

    /**
     * Ce que la carte et la bulle d'un dossier ou d'un film épinglé montrent. [compte] = nom de son compte, pour la
     * pastille verte. [tmdbId], [date] et [note] sont gardés avec l'épinglé (07/12/2026 23:33).
     */
    data class Fiche(
        val affiche: String?,
        val resume: String,
        val infos: String,
        val compte: String?,
        val tmdbId: String? = null,
        val date: String? = null,
        val note: Double? = null
    )

    /** Ce dossier est-il une œuvre (une série), donc avec une affiche ? */
    fun aUneFiche(id: String): Boolean =
        id.contains("folder_series_info_") || id.contains("folder_m3u_series_name_")

    /**
     * Ce titre est-il une radio, épinglable à l'accueil (Sébastien, 07/12/2026 23:46 : « tu peux épingler une radio
     * aussi ») ? Une radio à soi (« radio_ », table des radios) ou celle d'un compte M3U ou Enigma (isRadio). Jamais un
     * dossier de radios : il s'épingle comme les autres dossiers. Une radio n'a ni affiche ni résumé : son logo suffit,
     * rien n'est demandé à TheMovieDB.
     */
    fun estRadio(element: be.sebo.besoplayer.data.model.PlaylistItem?): Boolean =
        element != null && (element.isRadio || element.id.startsWith("radio_")) &&
            !element.id.startsWith("folder_") && !element.url.startsWith("folder://")

    /** Une radio à soi n'appartient à aucun compte : sa carte reste la même quel que soit le compte affiché. */
    fun radioASoi(element: be.sebo.besoplayer.data.model.PlaylistItem): Boolean = element.id.startsWith("radio_")

    /** Texte utile d'un champ de la liste : vide, « N/A », « null » ou « 0 » ne comptent pas. */
    fun utile(texte: String?): String? =
        texte?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", true) && !it.equals("null", true) && it != "0" }

    /** Note de la liste (« 7.8 », « 7,8 », « 7.8/10 ») en nombre, sinon null. */
    fun note(texte: String?): Double? =
        utile(texte)?.substringBefore('/')?.replace(',', '.')?.trim()?.toDoubleOrNull()?.takeIf { it > 0.0 && it <= 10.0 }

    /** Numéro TheMovieDB utilisable (« 12345 », « 12345.0 »), sinon null. */
    fun numeroTmdb(texte: String?): String? =
        utile(texte)?.removeSuffix(".0")?.takeIf { n -> n.all(Char::isDigit) && n.trimStart('0').isNotEmpty() }

    // « [Prime] » : nom du compte que la liste met devant ses titres
    private val REGEX_COMPTE_DEVANT = Regex("^\\s*\\[[^\\]]{1,40}\\]\\s*")

    /** Nom réduit d'une série : sans « [compte] », « |FR| », « (MULTI) », année, ponctuation, casse ni espaces doublés. */
    fun nomReduit(nom: String?): String =
        if (nom.isNullOrBlank()) "" else RechercheTmdb.normaliser(RechercheTmdb.requete(REGEX_COMPTE_DEVANT.replace(nom, "")).texte)

    /** Même série ? « |FR| Power  : Nemesis (MULTI) » (dossier) et « |FR| Power : Nemesis » (épisode) : oui. */
    fun memeSerie(nomDossier: String?, nomSerie: String?): Boolean {
        val a = nomReduit(nomDossier)
        return a.isNotEmpty() && a == nomReduit(nomSerie)
    }

    /**
     * Les épisodes de l'historique de lecture qui appartiennent à la série d'un dossier épinglé (07/12/2026 23:15) :
     * même compte quand on le connaît, et même numéro de série ou même nom. Ceux qui ont une affiche en ligne d'abord.
     * Sert aux comptes dont les séries ne sont pas dans la liste (serveur Enigma, M3U) et aux séries que TheMovieDB
     * ne connaît pas : l'épisode déjà regardé garde l'image et le résumé, sans rien demander à un serveur.
     * Un numéro de série seul ne suffit pas sans compte : deux comptes peuvent avoir le même.
     * Film épinglé ([idFilm] connu, 07/12/2026 23:40) : le même film (même numéro, ou même nom sans série).
     */
    fun depuisHistorique(
        historique: List<be.sebo.besoplayer.data.model.PlaylistItem>,
        nomDossier: String,
        serieId: String?,
        compteId: Long?,
        idFilm: String? = null
    ): List<be.sebo.besoplayer.data.model.PlaylistItem> =
        historique.filter { e ->
            val memeCompte = compteId != null && e.accountId == compteId
            val compteCompatible = compteId == null || e.accountId == null || e.accountId == compteId
            compteCompatible && if (idFilm != null) {
                e.id == idFilm || (e.seriesTitle.isNullOrBlank() && memeSerie(nomDossier, e.title))
            } else {
                (memeCompte && serieId != null && e.seriesId?.trim() == serieId) || memeSerie(nomDossier, e.seriesTitle)
            }
        }.sortedBy { e -> if (utile(e.logo)?.startsWith("http", ignoreCase = true) == true) 0 else 1 }
}
