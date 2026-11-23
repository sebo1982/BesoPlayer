package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Noms de chaînes et guide des programmes (23/11/2026, lot enigma-guide).
 *
 * Un serveur Enigma (enigma2.php) colle l'émission en cours au nom de chaque chaîne :
 * « |FR| TF1 HD [10:00 - 10:55] + 34.6 min   Les feux de l'amour » (constaté sur la télé de Sébastien).
 * Le guide cherchait donc une chaîne portant ce nom entier et ne la trouvait jamais. Ici :
 * - [separer] rend le nom seul (« |FR| TF1 HD ») et l'émission (heures, minutes restantes, titre) ;
 * - [programme] fait de cette émission un programme daté, utilisé quand le guide n'a rien pour la chaîne ;
 * - [normaliserPourGuide] simplifie un nom pour le rapprocher du guide, « |FR| » avec une barre devant compris.
 * Aucune dépendance Android : tout se teste sur le PC.
 */
object NomChaine {

    /** Émission lue dans le nom : heures de début et de fin en minutes depuis minuit, minutes restantes, titre. */
    data class EmissionDuNom(val debutMinutes: Int, val finMinutes: Int, val resteMinutes: Double?, val titre: String)

    /** Nom de la chaîne sans l'émission, et l'émission si le nom en contenait une. */
    data class NomSepare(val nom: String, val emission: EmissionDuNom?)

    // « nom [HH:MM - HH:MM] + 34.6 min titre » ; les minutes restantes et le titre peuvent manquer.
    private val EMISSION = Regex(
        """^(.*?)\s*\[\s*(\d{1,2})[:h](\d{2})\s*-\s*(\d{1,2})[:h](\d{2})\s*]\s*(?:\+\s*(\d+(?:[.,]\d+)?)\s*min\.?)?\s*(.*)$""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    private val ESPACES_INTERNES = Regex("""\s+""")

    /** Écart toléré entre l'heure de fin écrite et celle déduite des minutes restantes (même fuseau que l'appareil). */
    private const val TOLERANCE_MS = 15 * 60_000L
    private const val MINUTE_MS = 60_000L
    private const val JOUR_MINUTES = 24 * 60

    fun separer(titre: String): NomSepare {
        val m = EMISSION.find(titre) ?: return NomSepare(titre, null)
        val nom = m.groupValues[1].trim()
        if (nom.isEmpty()) return NomSepare(titre, null)
        val hDebut = m.groupValues[2].toInt()
        val mDebut = m.groupValues[3].toInt()
        val hFin = m.groupValues[4].toInt()
        val mFin = m.groupValues[5].toInt()
        if (hDebut > 23 || hFin > 23 || mDebut > 59 || mFin > 59) return NomSepare(titre, null)
        val reste = m.groupValues[6].takeIf { it.isNotEmpty() }?.replace(',', '.')?.toDoubleOrNull()
        val titreEmission = m.groupValues[7].trim().replace(ESPACES_INTERNES, " ")
        return NomSepare(nom, EmissionDuNom(hDebut * 60 + mDebut, hFin * 60 + mFin, reste, titreEmission))
    }

    /** Le nom seul, sans l'émission éventuellement collée par le serveur. */
    fun sansEmission(titre: String): String = separer(titre).nom

    /**
     * Programme daté de l'émission lue dans le nom, rangé sous la clé de la chaîne dans le guide.
     * La fin vient de l'heure écrite, sur l'horloge de l'appareil, si elle concorde avec les minutes restantes
     * (à 15 minutes près) ; sinon des minutes restantes seules (serveur dans un autre fuseau).
     * Rien sans titre d'émission, ou pour une durée nulle.
     */
    fun programme(
        emission: EmissionDuNom,
        cle: String,
        maintenantMs: Long,
        fuseau: TimeZone = TimeZone.getDefault()
    ): EpgProgram? {
        if (emission.titre.isEmpty()) return null
        val duree = ((emission.finMinutes - emission.debutMinutes) % JOUR_MINUTES + JOUR_MINUTES) % JOUR_MINUTES
        if (duree == 0) return null
        val finSelonReste = emission.resteMinutes?.let { maintenantMs + (it * MINUTE_MS).roundToLong() }
        val finSelonHeure = occurrenceLaPlusProche(emission.finMinutes, finSelonReste ?: maintenantMs, fuseau)
        val fin = when {
            finSelonReste == null -> finSelonHeure
            abs(finSelonHeure - finSelonReste) <= TOLERANCE_MS -> finSelonHeure
            else -> (finSelonReste.toDouble() / MINUTE_MS).roundToLong() * MINUTE_MS
        }
        return EpgProgram(channelId = cle, title = emission.titre, startTime = fin - duree * MINUTE_MS, endTime = fin)
    }

    /** Le programme s'il est en cours à cet instant, sinon rien. */
    fun enCours(programme: EpgProgram?, maintenantMs: Long): EpgProgram? =
        programme?.takeIf { maintenantMs >= it.startTime && maintenantMs < it.endTime }

    // --- Simplification des noms pour le guide (reprise à l'identique d'EpgRepository, plus « |FR| ») ---
    private val PREFIXE_COMPTE = Regex("""^\[.*?]\s*""")
    // « FR: », « FR | », « FR- », et depuis le 23/11/2026 « |FR| » (barre devant, comme chez le fournisseur Enigma).
    private val PREFIXE_PAYS = Regex("""^\|?\s*[a-z]{2,3}\s*[:|\\-]\s*""")
    private val ESPACES = Regex("""\s+""")
    private val SEPARATEURS = Regex("""[:\-|]""")
    private val NON_ALPHANUM = Regex("""[^a-z0-9]""")

    /** Nom simplifié d'une chaîne pour le rapprocher du guide : « |FR| TF1 HD » et « TF1 » donnent « tf1 ». */
    fun normaliserPourGuide(nom: String): String {
        var n = nom.lowercase().trim()
        n = PREFIXE_COMPTE.replace(n, "")
        n = PREFIXE_PAYS.replace(n, "")
        n = ESPACES.replace(n, "")
        n = SEPARATEURS.replace(n, "")
        val est4k = n.contains("4k") || n.contains("uhd")
        n = n.replace("fhd", "")
            .replace("hd", "")
            .replace("sd", "")
            .replace("hevc", "")
            .replace("4k", "")
            .replace("uhd", "")
            .replace("1080p", "")
            .replace("720p", "")
        val base = NON_ALPHANUM.replace(n, "")
        return if (est4k) "${base}_4k" else base
    }

    private fun occurrenceLaPlusProche(minutes: Int, reference: Long, fuseau: TimeZone): Long =
        (-1..1).map { decalage ->
            Calendar.getInstance(fuseau).apply {
                timeInMillis = reference
                add(Calendar.DAY_OF_YEAR, decalage)
                set(Calendar.HOUR_OF_DAY, minutes / 60)
                set(Calendar.MINUTE, minutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }.minByOrNull { abs(it - reference) }!!
}
