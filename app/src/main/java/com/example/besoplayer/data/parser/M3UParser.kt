package com.example.besoplayer.data.parser

import android.util.Log
import com.example.besoplayer.data.model.PlaylistItem
import okio.BufferedSource

/**
 * Lecteur de listes M3U étendues (#EXTINF avec attributs tvg-*, group-title, catchup…).
 *
 * Résiste aux listes des fournisseurs : marque invisible en tête de fichier, fins de ligne Windows,
 * virgules dans les titres ou dans les attributs entre guillemets, attributs dans n'importe quel ordre,
 * en majuscules ou minuscules, entre guillemets doubles, simples ou sans guillemets.
 * L'identifiant d'une entrée (m3u_<rang>_<empreinte de l'adresse>) ne change pas : favoris et historique en dépendent.
 */
object M3UParser {
    private const val TAG = "M3UParser"
    private const val MARQUE_ENCODAGE = '\uFEFF'
    private const val EXTINF = "#EXTINF:"

    fun parse(lines: Sequence<String>): List<PlaylistItem> {
        val items = mutableListOf<PlaylistItem>()

        var currentTitle = ""
        var currentLogo: String? = null
        var currentGroup: String? = null
        var currentTvgId: String? = null
        var lastExtractedTmdbId: String? = null
        var lastExtractedImdbId: String? = null
        var isRadio = false
        var currentCatchup: String? = null
        var currentCatchupDays: Int? = null
        var currentCatchupSource: String? = null

        var index = 0
        for (line in lines) {
            var trimmed = line.trim()
            if (trimmed.isNotEmpty() && trimmed[0] == MARQUE_ENCODAGE) {
                trimmed = trimmed.trimStart(MARQUE_ENCODAGE).trim()
                // Avant, cette marque faisait de la première ligne une fausse chaîne de rang 0 :
                // le rang est gardé pour que les identifiants des vraies chaînes ne changent pas.
                if (trimmed.startsWith("#")) index++
            }
            if (trimmed.isEmpty()) continue

            when {
                trimmed.startsWith(EXTINF, ignoreCase = true) -> {
                    val entree = lireExtinf(trimmed)
                    val attributs = entree.attributs
                    currentTitle = entree.titre

                    currentLogo = attributs["tvg-logo"]
                    currentGroup = attributs["group-title"]
                    currentTvgId = attributs["tvg-id"]
                    val currentTmdbId = attributs["tmdb-id"] ?: attributs["tmdb_id"]
                    val currentImdbId = attributs["imdb-id"] ?: attributs["imdb_id"]

                    val catchupAttr = attributs["catchup"]
                    val catchupDaysAttr = attributs["catchup-days"] ?: attributs["catchup-time"]
                    currentCatchup = catchupAttr
                    currentCatchupDays = catchupDaysAttr?.toIntOrNull() ?: if (!catchupAttr.isNullOrBlank()) 7 else null
                    currentCatchupSource = attributs["catchup-source"]

                    val radioAttr = attributs["radio"]
                    isRadio = radioAttr?.lowercase() == "true" ||
                              currentGroup?.uppercase()?.contains("RADIO") == true

                    if (currentTitle.isBlank()) {
                        currentTitle = attributs["tvg-name"] ?: ""
                    }

                    // Stockage temporaire des IDs
                    lastExtractedTmdbId = currentTmdbId
                    lastExtractedImdbId = currentImdbId
                }

                // Ligne URL
                !trimmed.startsWith("#") -> {
                    val finalTitle = currentTitle.ifBlank { "Chaîne ${items.size + 1}" }
                    val finalGroup = currentGroup?.ifBlank { "Général" } ?: "Général"

                    // Détection automatique du contenu Adulte
                    val isAdult = finalGroup.uppercase().contains("ADULT") ||
                                 finalGroup.uppercase().contains("XXX") ||
                                 finalGroup.contains("18+") ||
                                 finalTitle.uppercase().contains("ADULT") ||
                                 finalTitle.uppercase().contains("XXX") ||
                                 finalTitle.contains("18+")

                    items.add(
                        PlaylistItem(
                            title = finalTitle,
                            url = trimmed,
                            logo = currentLogo,
                            group = finalGroup,
                            id = "m3u_${index}_${trimmed.hashCode()}",
                            tvgId = currentTvgId,
                            isLocked = isAdult,
                            isRadio = isRadio,
                            tmdbId = lastExtractedTmdbId,
                            imdbId = lastExtractedImdbId,
                            categoryId = finalGroup,
                            catchup = currentCatchup,
                            catchupDays = currentCatchupDays,
                            catchupSource = currentCatchupSource
                        )
                    )
                    index++

                    // Reset pour l'item suivant
                    currentTitle = ""
                    currentLogo = null
                    currentGroup = null
                    currentTvgId = null
                    isRadio = false
                    lastExtractedTmdbId = null
                    lastExtractedImdbId = null
                    currentCatchup = null
                    currentCatchupDays = null
                    currentCatchupSource = null
                }
            }
        }

        Log.d(TAG, "Parsing terminé: ${items.size} éléments trouvés")
        return items
    }

    /**
     * Début d'une liste (8 Ko au plus) sans la consommer. Une liste plus courte est lue en entière
     * (readUtf8(8192) échouait sur toute liste de moins de 8 Ko).
     */
    fun apercu(source: BufferedSource, octets: Long = 8192): String {
        val copie = source.peek()
        copie.request(octets)
        return copie.buffer.readUtf8(minOf(octets, copie.buffer.size))
    }

    /** Vrai si le début d'un fichier ressemble à une liste M3U (avec ou sans en-tête #EXTM3U). */
    fun ressembleAUneListe(debut: String): Boolean =
        debut.contains("#EXTM3U", ignoreCase = true) || debut.contains(EXTINF, ignoreCase = true)

    // --- Interne ---

    private class Extinf(val attributs: Map<String, String>, val titre: String)

    /**
     * Découpe « #EXTINF:-1 cle="valeur" cle2='valeur' cle3=valeur,Titre ».
     * Le titre commence après la première virgule hors guillemets ; si les guillemets sont mal fermés,
     * on reprend l'ancienne règle (après la dernière virgule).
     */
    private fun lireExtinf(ligne: String): Extinf {
        val corps = ligne.substring(EXTINF.length)
        val separateur = premiereVirguleHorsGuillemets(corps) ?: corps.lastIndexOf(',').takeIf { it >= 0 }
        val partieAttributs = if (separateur != null) corps.substring(0, separateur) else corps
        val titre = if (separateur != null) corps.substring(separateur + 1).trim() else ""
        return Extinf(lireAttributs(partieAttributs), titre)
    }

    private fun premiereVirguleHorsGuillemets(texte: String): Int? {
        var guillemet: Char? = null
        for (i in texte.indices) {
            val c = texte[i]
            when {
                guillemet != null -> if (c == guillemet) guillemet = null
                c == '"' -> guillemet = c
                c == '\'' && i > 0 && texte[i - 1] == '=' -> guillemet = c
                c == ',' -> return i
            }
        }
        return null
    }

    /** Attributs « nom=valeur » ; noms en minuscules ; le premier gagne si un nom revient. */
    private fun lireAttributs(texte: String): Map<String, String> {
        val resultat = HashMap<String, String>()
        val n = texte.length
        var i = 0
        while (i < n) {
            while (i < n && !estCaractereDeNom(texte[i])) i++
            val debutNom = i
            while (i < n && estCaractereDeNom(texte[i])) i++
            if (debutNom == i) break
            val nom = texte.substring(debutNom, i)
            var j = i
            while (j < n && texte[j] == ' ') j++
            if (j >= n || texte[j] != '=') {
                i = j
                continue
            }
            j++
            val valeur: String?
            if (j < n && (texte[j] == '"' || texte[j] == '\'')) {
                val guillemet = texte[j]
                val fin = texte.indexOf(guillemet, j + 1)
                if (fin == -1) {
                    valeur = texte.substring(j + 1)
                    i = n
                } else {
                    valeur = texte.substring(j + 1, fin)
                    i = fin + 1
                }
            } else {
                var fin = j
                while (fin < n && texte[fin] != ' ' && texte[fin] != '"' && texte[fin] != '\'') fin++
                // Valeur vide sans guillemets (« tvg-logo= ») : ignorée, comme avant
                valeur = if (fin > j) texte.substring(j, fin) else null
                i = fin
            }
            val cle = nom.lowercase()
            if (valeur != null && cle !in resultat) resultat[cle] = valeur.trim()
        }
        return resultat
    }

    private fun estCaractereDeNom(c: Char): Boolean = c.isLetterOrDigit() || c == '-' || c == '_'
}
