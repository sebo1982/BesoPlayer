package com.example.besoplayer.util

import com.example.besoplayer.data.model.ReglagesBackup
import com.example.besoplayer.data.model.UserProfile
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/**
 * Fusion d'une sauvegarde avec ce que l'appareil a déjà (22/11/2026).
 * Règle commune : ce qui existe sur l'appareil gagne toujours, la sauvegarde ne fait que compléter.
 * - Passage vers l'appli au nouveau nom interne : l'appareil est vide, tout est repris.
 * - Envoi téléphone -> télé (même sauvegarde) : la télé garde ses propres choix.
 */
object FusionSauvegarde {

    private val gson = Gson()

    /**
     * Profils après import. Un profil absent de l'appareil est ajouté, avec son identifiant, pour que
     * sa progression (rangée par identifiant de profil) redevienne visible. Le profil principal
     * (« default ») prend le nom et la couleur de la sauvegarde seulement s'il n'a jamais été modifié ici.
     * Rend la liste d'origine (le même objet) quand rien ne change.
     */
    fun profils(locaux: List<UserProfile>, sauvegarde: List<UserProfile>?): List<UserProfile> {
        if (sauvegarde.isNullOrEmpty()) return locaux
        val resultat = locaux.toMutableList()
        var change = false
        for (p in sauvegarde) {
            if (p.id.isBlank()) continue
            val i = resultat.indexOfFirst { it.id == p.id }
            if (i < 0) {
                resultat.add(p)
                change = true
            } else if (p.id == UserProfile.DEFAULT_USER.id &&
                resultat[i] == UserProfile.DEFAULT_USER && p != UserProfile.DEFAULT_USER
            ) {
                resultat[i] = p
                change = true
            }
        }
        return if (change) resultat else locaux
    }

    /**
     * Réglages à écrire sur l'appareil : ceux de la sauvegarde qui n'y ont jamais été choisis
     * (null dans [locaux]). Les durées de générique se complètent série par série.
     * Un champ null dans le résultat = rien à écrire.
     */
    fun reglagesACompleter(locaux: ReglagesBackup, sauvegarde: ReglagesBackup?): ReglagesBackup {
        if (sauvegarde == null) return ReglagesBackup()
        return ReglagesBackup(
            seriesIntroDurations = dureesGeneriques(locaux.seriesIntroDurations, sauvegarde.seriesIntroDurations),
            autoSkipIntros = sauvegarde.autoSkipIntros.takeIf { locaux.autoSkipIntros == null },
            autoPlayNext = sauvegarde.autoPlayNext.takeIf { locaux.autoPlayNext == null },
            consecutiveEpisodesCount = sauvegarde.consecutiveEpisodesCount.takeIf { locaux.consecutiveEpisodesCount == null },
            defaultAudioLang = sauvegarde.defaultAudioLang.takeIf { locaux.defaultAudioLang == null },
            defaultVideoLang = sauvegarde.defaultVideoLang.takeIf { locaux.defaultVideoLang == null },
            askProfileOnStartup = sauvegarde.askProfileOnStartup.takeIf { locaux.askProfileOnStartup == null }
        )
    }

    /**
     * Durées de générique apprises (nom de série -> durée) : celles de la sauvegarde s'ajoutent pour les
     * séries que l'appareil ne connaît pas, valeurs recopiées telles quelles. Rend null quand il n'y a rien
     * à écrire, quand la sauvegarde est illisible, ou quand les durées de l'appareil sont illisibles
     * (on n'écrase jamais ce qu'on ne sait pas lire).
     */
    fun dureesGeneriques(locales: String?, sauvegarde: String?): String? {
        val ajout = lireObjet(sauvegarde) ?: return null
        if (ajout.size() == 0) return null
        val base = if (locales.isNullOrBlank()) JsonObject() else lireObjet(locales) ?: return null
        var change = false
        for ((serie, duree) in ajout.entrySet()) {
            if (!base.has(serie)) {
                base.add(serie, duree)
                change = true
            }
        }
        return if (change) gson.toJson(base) else null
    }

    private fun lireObjet(json: String?): JsonObject? {
        if (json.isNullOrBlank()) return null
        return try {
            gson.fromJson(json, JsonElement::class.java)?.takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        }
    }
}
