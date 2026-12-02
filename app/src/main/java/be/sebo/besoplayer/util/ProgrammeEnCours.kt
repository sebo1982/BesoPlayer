package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Émission en cours de la chaîne qui joue, dans la barre de lecture (télé et téléphone) et dans la notification du
 * téléphone (Sébastien, 01/12/2026 : « voir le titre joué dans la barre de lecture (le programme joué pour une
 * chaîne) »).
 *
 * Avant, les deux barres n'affichaient que le nom de la chaîne, et la notification la chaîne et sa catégorie ;
 * l'émission n'apparaissait que dans les listes. PlayerViewModel relit le guide au changement de chaîne puis à la fin
 * de chaque émission ([delaiAvantRelecture]) : une demande par émission, pas de boucle à la minute.
 */
object ProgrammeEnCours {

    /** Sans émission connue (guide pas encore chargé, chaîne sans guide) : nouvel essai dans 5 minutes. */
    const val SANS_EMISSION_MS = 5 * 60_000L

    /** Relecture au plus tôt 5 s après la précédente, même si le guide annonce une fin immédiate. */
    const val DELAI_MINIMUM_MS = 5_000L

    /** Relecture au moins toutes les 30 minutes : un guide remis à jour entre-temps est pris en compte. */
    const val DELAI_MAXIMUM_MS = 30 * 60_000L

    /** Marge après la fin annoncée, pour lire la suivante et pas encore celle qui se termine. */
    const val MARGE_FIN_MS = 1_000L

    /**
     * Vrai pour une chaîne en direct : ni film, ni épisode, ni série, ni replay (PositionDepart.garderPosition), ni
     * radio, ni dossier, ni vidéo téléchargée ou fichier du téléphone. Un replay garde l'identifiant de sa chaîne :
     * sans cette règle, il afficherait l'émission du direct.
     */
    fun concerne(item: PlaylistItem?): Boolean {
        if (item == null) return false
        if (item.isRadio || item.id.startsWith("radio_") || item.isFolder) return false
        if (item.id.startsWith("download_")) return false
        val adresse = item.url.trim()
        if (adresse.startsWith("content://") || adresse.startsWith("file://") || adresse.startsWith("/")) return false
        return !PositionDepart.garderPosition(item)
    }

    /** Part de l'émission déjà passée, de 0 à 1. */
    fun avancement(emission: EpgProgram, maintenant: Long): Float {
        val duree = emission.endTime - emission.startTime
        if (duree <= 0L) return 0f
        return ((maintenant - emission.startTime).toFloat() / duree.toFloat()).coerceIn(0f, 1f)
    }

    /** Attente avant de relire le guide : jusqu'à la fin de l'émission (plus 1 s), bornée entre 5 s et 30 min. */
    fun delaiAvantRelecture(emission: EpgProgram?, maintenant: Long): Long {
        if (emission == null) return SANS_EMISSION_MS
        return (emission.endTime - maintenant + MARGE_FIN_MS).coerceIn(DELAI_MINIMUM_MS, DELAI_MAXIMUM_MS)
    }

    /** Heure comme dans les listes de chaînes (ChannelItem) : « 20h00 ». */
    fun heure(instant: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("HH'h'mm", Locale.FRANCE).apply { timeZone = zone }.format(Date(instant))

    /** Ligne de la notification : « Star Academy · 20h00 - 21h30 ». */
    fun ligneNotification(emission: EpgProgram, zone: TimeZone = TimeZone.getDefault()): String =
        "${emission.title.trim()} · ${heure(emission.startTime, zone)} - ${heure(emission.endTime, zone)}"

    /**
     * Deuxième ligne de la notification et de l'écran verrouillé : l'émission en cours d'une chaîne en direct sur le
     * téléphone, sinon la catégorie, comme avant. La télé garde la catégorie : elle n'a pas de notification.
     */
    fun artisteNotification(
        chaine: PlaylistItem?,
        emission: EpgProgram?,
        estTele: Boolean,
        zone: TimeZone = TimeZone.getDefault()
    ): String =
        if (!estTele && emission != null && emission.title.isNotBlank() && concerne(chaine)) ligneNotification(emission, zone)
        else chaine?.group ?: ""
}
