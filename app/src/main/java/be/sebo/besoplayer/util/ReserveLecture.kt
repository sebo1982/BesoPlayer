package be.sebo.besoplayer.util

/**
 * Réserve de vidéo de la télé (13/12/2026, lot reserve-vod).
 *
 * Le 13/12 de 20:25 à 21:07, un épisode de Vigil s'arrêtait et repartait sans cesse sur la Bravia : la télé ne
 * recevait que ~9 Mbit/s, par à-coups, et l'épisode en demandait par moments un peu plus (le même serveur a ensuite
 * donné 15 Mbit/s à une télé qui téléchargeait sans arrêt, puis ~9 à partir de 21:48 : voir util/ReserveDisque, qui
 * prend le relais sur le stockage quand cette réserve ne suffit plus). La télé ne gardait que 15 s d'avance,
 * ne reprenait le téléchargement qu'une fois redescendue à 5 s (réglage officiel de Media3 : il charge jusqu'au
 * maximum, puis attend d'être repassé sous le minimum) et repartait dès 3 s après un arrêt : la moindre scène lourde
 * vidait la réserve. Règles de la télé depuis :
 *  - chaînes en direct : INCHANGÉES (5 s / 15 s, départ 1,5 s, reprise 3 s) ; un direct n'a rien à prendre d'avance ;
 *  - films, épisodes, replays (toute vidéo à durée connue) : jusqu'à 2 min d'avance, remplie en continu ; départ
 *    à 1,5 s, aussi après un saut dans la vidéo (Media3 ne compte pas un saut comme un arrêt) ; reprise à 10 s après
 *    un arrêt, pour ne pas enchaîner les petits arrêts ;
 *  - mémoire : au plus un quart du tas de l'appli (128 Mo sur la Bravia, tas de 512 Mo grâce à largeHeap), et pas
 *    plus de 15 s d'avance quand le tas est presque plein ou qu'Android signale un manque de mémoire (5 min).
 * Rien d'Android ici : testable seul (ReserveLectureTest). Le réglage du lecteur est dans util/ChargementTele.
 * Téléphone : inchangé (di/PlayerModule).
 */
object ReserveLecture {

    /** Avance pour démarrer une vidéo, et après un saut. */
    const val DEPART_MS = 1_500
    /** Direct : le téléchargement reprend sous 5 s d'avance… */
    const val DIRECT_MIN_MS = 5_000
    /** … et s'arrête à 15 s. */
    const val DIRECT_MAX_MS = 15_000
    /** Direct : reprise après un arrêt. */
    const val DIRECT_REPRISE_MS = 3_000
    /** Films et épisodes : avance visée, remplie en continu. */
    const val VOD_MAX_MS = 120_000
    /** Films et épisodes : reprise après un arrêt. */
    const val VOD_REPRISE_MS = 10_000

    const val DIRECT_MAX_US = DIRECT_MAX_MS * 1_000L

    /** Plafond en octets de la réserve : un quart du tas, entre ces deux bornes. */
    const val OCTETS_MAX = 128 * 1024 * 1024
    const val OCTETS_MIN = 32 * 1024 * 1024
    /** Au-dessous de ce tas libre, un film ne prend pas plus de 15 s d'avance. */
    const val TAS_LIBRE_MIN_OCTETS = 48L * 1024 * 1024
    /** Durée du frein après un manque de mémoire signalé par Android. */
    const val FREIN_MS = 5 * 60_000L

    // Niveaux d'Android pendant que l'appli tourne (ComponentCallbacks2)
    private const val NIVEAU_MEMOIRE_BASSE = 10      // TRIM_MEMORY_RUNNING_LOW
    private const val NIVEAU_MEMOIRE_CRITIQUE = 15   // TRIM_MEMORY_RUNNING_CRITICAL

    @Volatile private var freinJusqua = 0L

    /** Plafond en octets pour un tas maximal donné (Runtime.maxMemory). */
    fun plafondOctets(tasMaxOctets: Long): Int =
        (tasMaxOctets / 4).coerceIn(OCTETS_MIN.toLong(), OCTETS_MAX.toLong()).toInt()

    /**
     * Film, épisode ou replay : une vidéo à durée connue, qui n'est pas un direct, et plus la place réservée qui
     * attend que le flux soit ouvert (durée encore inconnue). Tout le reste suit les règles du direct.
     */
    fun estVod(dureeUs: Long, direct: Boolean, provisoire: Boolean): Boolean =
        !direct && !provisoire && dureeUs > 0

    /**
     * Chaîne en direct, comme avant le 13/12 (DefaultLoadControl de Media3 1.9.4, réglé 5 s / 15 s) : charge sous
     * 5 s d'avance, s'arrête à 15 s, garde son élan entre les deux. Rend le nouvel état « en train de charger ».
     */
    fun chargerDirect(chargeait: Boolean, reserveUs: Long, vitesse: Float): Boolean {
        val maxUs = DIRECT_MAX_US
        var minUs = DIRECT_MIN_MS * 1_000L
        if (vitesse > 1f) minUs = minOf(Math.round(minUs.toDouble() * vitesse), maxUs)
        minUs = maxOf(minUs, 500_000L)
        return when {
            reserveUs < minUs -> true
            reserveUs >= maxUs -> false
            else -> chargeait
        }
    }

    /** Film ou épisode : au-delà de l'avance d'un direct, on ne continue que si la mémoire le permet. */
    fun vodPeutAllerAuDela(reserveUs: Long, tasLibreOctets: Long, freine: Boolean): Boolean =
        reserveUs < DIRECT_MAX_US || (!freine && tasLibreOctets >= TAS_LIBRE_MIN_OCTETS)

    /**
     * Reprise d'un direct après un arrêt : 3 s d'avance, ou la moitié du décalage visé sur le direct s'il est plus
     * court (même règle que Media3). [decalageDirectUs] : null si le flux n'en a pas.
     */
    fun repriseDirectAtteinte(reserveLectureUs: Long, decalageDirectUs: Long?): Boolean {
        var seuil = DIRECT_REPRISE_MS * 1_000L
        if (decalageDirectUs != null) seuil = minOf(decalageDirectUs / 2, seuil)
        return seuil <= 0 || reserveLectureUs >= seuil
    }

    /** Vrai pour les niveaux où Android manque de mémoire alors que l'appli tourne (10 et 15). */
    fun doitFreiner(niveau: Int): Boolean = niveau == NIVEAU_MEMOIRE_BASSE || niveau == NIVEAU_MEMOIRE_CRITIQUE

    /** Pendant 5 min, les films ne prennent pas plus de 15 s d'avance. */
    fun freiner(maintenantMs: Long) { freinJusqua = maintenantMs + FREIN_MS }

    fun freine(maintenantMs: Long): Boolean = maintenantMs < freinJusqua

    /** Pour les tests. */
    internal fun leverFrein() { freinJusqua = 0L }
}
