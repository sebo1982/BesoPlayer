package com.example.besoplayer.data.parser

import android.util.Log
import com.example.besoplayer.data.model.PlaylistItem

object M3UParser {
    private const val TAG = "M3UParser"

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
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            when {
                trimmed.startsWith("#EXTINF:") -> {
                    // Extraction du titre (après la dernière virgule)
                    val commaIndex = trimmed.lastIndexOf(",")
                    currentTitle = if (commaIndex != -1 && commaIndex < trimmed.length - 1) {
                        trimmed.substring(commaIndex + 1).trim()
                    } else {
                        ""
                    }

                    // Extraction robuste des attributs
                    currentLogo = extractAttribute(trimmed, "tvg-logo")
                    currentGroup = extractAttribute(trimmed, "group-title")
                    currentTvgId = extractAttribute(trimmed, "tvg-id")
                    val currentTmdbId = extractAttribute(trimmed, "tmdb-id") ?: extractAttribute(trimmed, "tmdb_id")
                    val currentImdbId = extractAttribute(trimmed, "imdb-id") ?: extractAttribute(trimmed, "imdb_id")
                    
                    val catchupAttr = extractAttribute(trimmed, "catchup")
                    val catchupDaysAttr = extractAttribute(trimmed, "catchup-days") ?: extractAttribute(trimmed, "catchup-time")
                    currentCatchup = catchupAttr
                    currentCatchupDays = catchupDaysAttr?.toIntOrNull() ?: if (!catchupAttr.isNullOrBlank()) 7 else null
                    currentCatchupSource = extractAttribute(trimmed, "catchup-source")

                    val radioAttr = extractAttribute(trimmed, "radio")
                    isRadio = radioAttr?.lowercase() == "true" || 
                              currentGroup?.uppercase()?.contains("RADIO") == true
                    
                    if (currentTitle.isBlank()) {
                        currentTitle = extractAttribute(trimmed, "tvg-name") ?: ""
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

    private fun extractAttribute(line: String, attrName: String): String? {
        val start = line.indexOf(attrName)
        if (start == -1) return null

        val equalsIndex = line.indexOf('=', start + attrName.length)
        if (equalsIndex == -1 || equalsIndex > start + attrName.length + 2) return null

        val valueStart = equalsIndex + 1
        if (valueStart < line.length && line[valueStart] == '"') {
            val end = line.indexOf('"', valueStart + 1)
            if (end != -1) {
                return line.substring(valueStart + 1, end).trim()
            }
        } else if (valueStart < line.length) {
            var end = valueStart
            while (end < line.length && line[end] != ' ' && line[end] != ',' && line[end] != '"' && line[end] != '\'') {
                end++
            }
            if (end > valueStart) {
                return line.substring(valueStart, end).trim()
            }
        }
        return null
    }
}
