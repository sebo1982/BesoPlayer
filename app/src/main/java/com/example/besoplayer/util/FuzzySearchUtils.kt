package com.example.besoplayer.util

import java.text.Normalizer
import kotlin.math.min

object FuzzySearchUtils {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALPHANUMERIC_REGEX = Regex("[^a-z0-9\\s]")
    private val WHITESPACE_REGEX = Regex("\\s+")

    /**
     * Normalise une chaîne : supprime les accents, met en minuscules, remplace les caractères spéciaux par des espaces.
     * Exemple: "L'Araignée-Man : Édition Spéciale" -> "l araignee man edition speciale"
     */
    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFD)
        val withoutAccents = DIACRITICS_REGEX.replace(normalized, "")
        val alphaNumeric = NON_ALPHANUMERIC_REGEX.replace(withoutAccents.lowercase(), " ")
        return WHITESPACE_REGEX.replace(alphaNumeric, " ").trim()
    }

    /**
     * Calcule la distance d'édition de Levenshtein entre deux chaînes.
     */
    fun levenshteinDistance(s1: String, s2: String): Int {
        if (s1 == s2) return 0
        if (s1.isEmpty()) return s2.length
        if (s2.isEmpty()) return s1.length

        val len1 = s1.length
        val len2 = s2.length
        var prev = IntArray(len2 + 1) { it }
        var curr = IntArray(len2 + 1)

        for (i in 0 until len1) {
            curr[0] = i + 1
            for (j in 0 until len2) {
                val cost = if (s1[i] == s2[j]) 0 else 1
                curr[j + 1] = min(
                    min(curr[j] + 1, prev[j + 1] + 1),
                    prev[j] + cost
                )
            }
            val temp = prev
            prev = curr
            curr = temp
        }
        return prev[len2]
    }

    /**
     * Calcule un score de pertinence entre 0 et 100 pour un titre/groupe par rapport à une requête.
     * Un score > 0 signifie qu'il y a correspondance (exacte, partielle ou tolérante aux fautes).
     */
    fun calculateScore(query: String, title: String, group: String? = null): Int {
        val normQuery = normalize(query)
        if (normQuery.isBlank()) return 0

        val normTitle = normalize(title)
        val normGroup = group?.let { normalize(it) } ?: ""

        if (normTitle.isBlank()) return 0

        // 1. Match exact
        if (normTitle == normQuery) return 100

        // 2. Début de chaîne exact
        if (normTitle.startsWith(normQuery)) return 95

        // 3. Contient la sous-chaîne exacte
        if (normTitle.contains(normQuery)) return 85

        val queryTokens = normQuery.split(" ").filter { it.isNotBlank() }
        val titleTokens = normTitle.split(" ").filter { it.isNotBlank() }
        val groupTokens = normGroup.split(" ").filter { it.isNotBlank() }

        if (queryTokens.isEmpty()) return 0

        var matchedTokens = 0
        var totalDistance = 0

        for (qToken in queryTokens) {
            var tokenMatched = false
            var bestTokenDist = Int.MAX_VALUE

            // Chercher dans les mots du titre
            for (tToken in titleTokens) {
                if (tToken.startsWith(qToken) || qToken.startsWith(tToken)) {
                    tokenMatched = true
                    bestTokenDist = 0
                    break
                }
                
                if (tToken.contains(qToken)) {
                    tokenMatched = true
                    bestTokenDist = 0
                    break
                }

                val maxAllowedDist = when {
                    qToken.length <= 3 -> 0
                    qToken.length <= 6 -> 1
                    qToken.length <= 10 -> 2
                    else -> 3
                }

                if (kotlin.math.abs(qToken.length - tToken.length) <= maxAllowedDist) {
                    val dist = levenshteinDistance(qToken, tToken)
                    if (dist <= maxAllowedDist && dist < bestTokenDist) {
                        tokenMatched = true
                        bestTokenDist = dist
                    }
                }
            }

            // Chercher dans le groupe si non trouvé dans le titre
            if (!tokenMatched && normGroup.isNotBlank()) {
                for (gToken in groupTokens) {
                    if (gToken.contains(qToken) || qToken.contains(gToken)) {
                        tokenMatched = true
                        bestTokenDist = 1
                        break
                    }
                }
            }

            if (tokenMatched) {
                matchedTokens++
                totalDistance += if (bestTokenDist == Int.MAX_VALUE) 0 else bestTokenDist
            }
        }

        // Tous les mots de la requête doivent trouver une correspondance (exacte ou tolérante)
        if (matchedTokens < queryTokens.size) return 0

        val baseScore = 75
        val penalty = totalDistance * 12
        return (baseScore - penalty).coerceAtLeast(30)
    }
}
