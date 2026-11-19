package com.example.besoplayer.util

import com.example.besoplayer.data.model.PlaylistItem

/**
 * Identifiants des éléments de liste (chaînes, films, séries, dossiers).
 *
 * Chaque ligne d'une liste de l'écran porte son identifiant comme clé : deux lignes avec le même
 * identifiant font planter l'appli (plantage du 19/11/2026 : « Key "folder_series_info_15_enigma2"
 * was already used », toutes les séries d'un compte Enigma2 avaient reçu le numéro « enigma2 »).
 */
object Identifiants {

    /** Ordre de lecture des paramètres pour une chaîne ou un film. */
    val CLES_FLUX = listOf("stream_id", "vod_id", "series_id", "id")

    /** Ordre de lecture des paramètres pour une série. */
    val CLES_SERIE = listOf("series_id", "stream_id", "id")

    /** Noms de programmes du serveur : jamais un numéro d'élément (enigma2.php, player_api.php…). */
    private val EXTENSIONS_PROGRAMME = listOf(".php", ".asp", ".aspx", ".jsp", ".cgi", ".pl")

    /**
     * Numéro d'un élément tiré de son adresse, quand le serveur ne le donne pas à part.
     *
     * D'abord les paramètres de l'adresse, dans l'ordre de [cles] (…enigma2.php?…&series_id=1234
     * donne 1234) ; sinon le dernier morceau du chemin sans son extension (…/live/u/p/553596.ts
     * donne 553596). Un nom de programme du serveur n'est jamais rendu : la réponse est alors vide.
     */
    fun depuisAdresse(adresse: String, cles: List<String> = CLES_FLUX): String {
        val propre = adresse.trim().substringBefore('#')
        if (propre.isEmpty()) return ""

        val requete = propre.substringAfter('?', "")
        if (requete.isNotEmpty()) {
            val parametres = requete.split('&').mapNotNull { morceau ->
                val egal = morceau.indexOf('=')
                if (egal <= 0) null
                else morceau.substring(0, egal).trim().lowercase() to morceau.substring(egal + 1).trim()
            }
            for (cle in cles) {
                val valeur = parametres.firstOrNull { it.first == cle }?.second
                if (!valeur.isNullOrBlank()) return valeur
            }
        }

        val chemin = propre.substringBefore('?').trimEnd('/')
        val sansSchema = chemin.substringAfter("://")
        if (!sansSchema.contains('/')) return ""
        val dernier = sansSchema.substringAfterLast('/')
        if (dernier.isEmpty()) return ""
        if (EXTENSIONS_PROGRAMME.any { dernier.endsWith(it, ignoreCase = true) }) return ""
        return if (dernier.contains('.')) dernier.substringBefore('.') else dernier
    }

    /**
     * Identifiant de secours, stable d'un lancement à l'autre (même texte, même identifiant),
     * pour un élément dont le serveur ne donne aucun numéro lisible.
     */
    fun deSecours(base: String): String = "h" + Integer.toHexString(base.hashCode())

    /**
     * La liste sans ses doublons d'identifiant (le premier est gardé, l'ordre ne change pas).
     * Sans doublon, la liste d'origine est rendue telle quelle. Avec [ou], les doublons retirés
     * sont notés dans le journal joint au prochain rapport de plantage.
     */
    fun sansDoublons(elements: List<PlaylistItem>, ou: String? = null): List<PlaylistItem> {
        if (elements.size < 2) return elements
        val vus = HashSet<String>(elements.size * 2)
        val resultat = ArrayList<PlaylistItem>(elements.size)
        var doublons = 0
        for (element in elements) {
            if (vus.add(element.id)) resultat.add(element) else doublons++
        }
        if (doublons == 0) return elements
        if (ou != null) {
            CrashJournal.note(ou, null, "$doublons élément(s) en double retiré(s) de la liste (même identifiant)")
        }
        return resultat
    }
}
