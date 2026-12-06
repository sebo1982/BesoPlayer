package be.sebo.besoplayer.util

/**
 * Reprise d'un direct au réveil de la télé (06/12/2026, Sébastien : « redémarrer le flux vidéo lors du réveil de la
 * télé si une chaîne était regardée lors de la mise en veille »).
 *
 * Constaté sur la Bravia (boîte noire du 04 au 06/12/2026 et historique des applis d'Android) : la télécommande ne
 * redémarre jamais la télé, elle la met en veille. Quelques secondes après l'écran éteint, la télé remet son accueil
 * par-dessus l'appli, et le lecteur passe à l'arrêt sans aucune erreur ; rien dans BesoPlayer ne l'arrête (ordre venu
 * de la télé, déduit). Au réveil, BesoPlayer revient au premier plan environ 9 s plus tard, mais la chaîne reste à
 * l'arrêt : il fallait la relancer à la main.
 *
 * Règles :
 * - à la mise en veille (écran éteint), le direct est retenu s'il joue, ou s'il a cessé de jouer dans les
 *   [ARRET_AVANT_VEILLE_MAX_MS] qui précèdent : l'arrêt de la télé peut arriver avant l'annonce de l'écran éteint ;
 * - un direct déjà en pause depuis plus longtemps, un film ou un épisode ne sont pas retenus (l'appelant ne
 *   signale que les directs) ;
 * - au réveil, le direct retenu est relancé une seule fois, dès que l'appli est de nouveau à l'écran, dans les
 *   [FENETRE_REVEIL_MS] qui suivent ; au-delà (autre appli, appli rouverte bien plus tard), il est oublié ;
 * - rien n'est relancé si une autre vidéo a été lancée entre-temps, ou si le lecteur joue déjà.
 *
 * Les heures sont celles de l'horloge du système depuis le démarrage (elapsedRealtime), qui continue pendant la veille.
 */
class RepriseReveil {

    companion object {
        /** Un direct qui a cessé de jouer au plus tant avant l'écran éteint compte comme « regardé à la veille ». */
        const val ARRET_AVANT_VEILLE_MAX_MS = 5_000L

        /** Délai après le réveil au-delà duquel on ne relance plus rien. */
        const val FENETRE_REVEIL_MS = 180_000L
    }

    private var directArrete: String? = null
    private var directArreteA = 0L
    private var aReprendre: String? = null
    private var reveilA: Long? = null

    /** Direct retenu à la dernière mise en veille, pas encore relancé ni oublié. */
    val retenu: String? get() = aReprendre

    /** Le direct [id] vient de cesser de jouer (arrêt, pause, erreur, changement de chaîne). */
    fun directInterrompu(id: String, maintenantMs: Long) {
        directArrete = id
        directArreteA = maintenantMs
    }

    /**
     * L'écran s'éteint. [directEnCours] : le direct qui joue en ce moment, sinon null. [videoAffichee] : la vidéo que
     * l'appli montre (même à l'arrêt), sinon null. Renvoie le direct retenu, ou null.
     */
    fun veille(directEnCours: String?, videoAffichee: String?, maintenantMs: Long): String? {
        val arreteJusteAvant = directArrete?.takeIf {
            it == videoAffichee && maintenantMs - directArreteA in 0..ARRET_AVANT_VEILLE_MAX_MS
        }
        aReprendre = directEnCours ?: arreteJusteAvant
        reveilA = null
        return aReprendre
    }

    /**
     * Le réglage « Relancer la chaîne au réveil de la télé » est éteint (07/12/2026, Sébastien : « la possibilité
     * d'activer ou non le redémarrage de la dernière chaîne dans menu > options > lecture ») : rien n'est retenu,
     * et ce qui l'était est oublié.
     */
    fun oublier() {
        aReprendre = null
        reveilA = null
    }

    /** L'écran se rallume. */
    fun reveil(maintenantMs: Long) {
        if (aReprendre != null) reveilA = maintenantMs
    }

    /**
     * L'appli est à l'écran et la télé est allumée. Renvoie le direct à relancer maintenant, une seule fois, ou null.
     * Avant le réveil (appli visible pendant que l'écran s'éteint), rien n'est consommé.
     */
    fun aRelancer(videoAffichee: String?, lecteurJoue: Boolean, maintenantMs: Long): String? {
        val id = aReprendre ?: return null
        val depuis = reveilA ?: return null
        aReprendre = null
        reveilA = null
        if (maintenantMs - depuis > FENETRE_REVEIL_MS) return null
        if (videoAffichee != id || lecteurJoue) return null
        return id
    }
}
