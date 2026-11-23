package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import be.sebo.besoplayer.data.model.PlaylistItem
import java.util.Calendar
import java.util.TimeZone

/**
 * Calculs du guide des programmes : quelles chaînes interroger, depuis quand, et quels programmes vont avec quelle chaîne.
 * Sortis de PlayerViewModel le 16/11/2026 (lot 4b2), à l'identique. Aucune dépendance Android : tout se teste sur le PC.
 */
object GuideProgrammes {

    /** Chaînes dont on lit le programme en cours : dossier ouvert ou liste active, sans dossiers ni radios, 2000 au plus. */
    fun elementsPourInstantane(dansDossier: Boolean, elementsDossier: List<PlaylistItem>, liste: List<PlaylistItem>): List<PlaylistItem> {
        val base = if (dansDossier) elementsDossier else liste
        return base.filter { !it.id.startsWith("folder_") && !it.id.startsWith("radio_") }
            .distinctBy { it.id }
            .take(2000)
    }

    /** Chaînes de départ du guide : celles du dossier ouvert (de préférence celles de son groupe), sinon la liste active. */
    fun elementsDeBase(
        dansDossier: Boolean,
        elementsDossier: List<PlaylistItem>,
        titreDossier: String?,
        liste: List<PlaylistItem>
    ): List<PlaylistItem> = when {
        dansDossier && elementsDossier.isNotEmpty() -> {
            if (!titreDossier.isNullOrBlank()) {
                val correspondants = elementsDossier.filter { dansLeGroupe(it, titreDossier) }
                if (correspondants.isNotEmpty()) correspondants else elementsDossier
            } else {
                elementsDossier
            }
        }
        dansDossier && !titreDossier.isNullOrBlank() -> liste.filter { dansLeGroupe(it, titreDossier) }
        else -> liste
    }

    /**
     * Chaînes dont on charge les programmes : celle en lecture d'abord, puis celles du compte actif
     * (ou toutes si aucune n'est à lui), puis tous les directs ; sans dossiers ni radios, sans doublon, 1000 au plus.
     */
    fun elementsAVerifier(
        base: List<PlaylistItem>,
        tousLesDirects: List<PlaylistItem>,
        compteId: Long?,
        enLecture: PlaylistItem?
    ): List<PlaylistItem> {
        val bruts = if (base.isNotEmpty()) base else tousLesDirects
        val actifs = if (compteId != null) {
            bruts.filter { it.accountId == compteId || it.accountId == null || it.accountId == 0L }
        } else {
            bruts
        }
        val repli = if (actifs.isNotEmpty()) actifs else bruts
        return ((if (enLecture != null) listOf(enLecture) else emptyList()) + repli + tousLesDirects)
            .filter { !it.id.startsWith("folder_") && !it.id.startsWith("radio_") }
            .distinctBy { it.id }
            .take(1000)
    }

    /** Début de la fenêtre du guide : il y a trois jours, à minuit (heure de l'appareil). */
    fun debutFenetre(maintenantMs: Long, fuseau: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(fuseau).apply {
            timeInMillis = maintenantMs
            add(Calendar.DAY_OF_YEAR, -3)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /**
     * Clé d'une chaîne dans le guide : son identifiant tvg-id, sinon son nom sans l'émission qu'un serveur
     * Enigma y colle (« |FR| TF1 HD [10:00 - 10:55] + 34.6 min … », 23/11/2026, util/NomChaine).
     * Un identifiant vide (portail sans xmltv_id) ne compte pas : le nom prend le relais.
     */
    fun cleCanal(item: PlaylistItem): String =
        item.tvgId?.takeIf { it.isNotBlank() } ?: NomChaine.sansEmission(item.title)

    /** Programmes d'une chaîne : par sa clé, puis par son nom, puis par son nom simplifié. */
    fun programmesPour(item: PlaylistItem, donnees: Map<String, List<EpgProgram>>): List<EpgProgram> =
        donnees[cleCanal(item)] ?: donnees[item.title] ?: donnees[TitresMedia.normalizeNameForEpg(item.title)] ?: emptyList()

    private fun dansLeGroupe(item: PlaylistItem, titre: String): Boolean =
        item.group.equals(titre, ignoreCase = true) || item.group?.contains(titre, ignoreCase = true) == true
}
