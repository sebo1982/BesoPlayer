package be.sebo.besoplayer.util

/**
 * Deux règles qui protègent la lecture sur la télé (27/11/2026).
 *
 * 1. Pas de mise à jour de listes en fond pendant une vidéo, sur la télé. Le 27/11 à 17:58, la mise à jour des séries
 *    de Prime a occupé les deux tiers du processeur de la Bravia pendant 4 minutes, avec un ménage de mémoire toutes
 *    les 3 s : TF1 est tombée à 4 images par seconde, puis s'est coupée. Une mise à jour demandée (premier
 *    chargement, actualisation à la main) passe toujours ; le téléphone, plus puissant, n'attend pas.
 *
 * 2. Un direct resté en attente 20 s est relancé. Le 27/11 de 18:03 à 18:08, TF1 est restée figée 5 minutes : lecteur
 *    en attente, aucune connexion ouverte, aucune erreur, donc aucune reprise. Les relances partagent le compteur de
 *    la reprise sur erreur : une chaîne vraiment morte n'est pas relancée sans fin.
 */
object GardeFouDirect {

    /** Attente sans image au-delà de laquelle un direct est relancé. */
    const val ATTENTE_MAX_MS = 20_000L

    /**
     * Cette mise à jour doit-elle se tenir hors des vidéos (util/HorsVideo : attendre 30 s sans vidéo, s'arrêter si
     * une vidéo démarre) ? Oui pour une mise à jour de fond sur la télé (28/11/2026).
     */
    fun tenirHorsVideo(estTele: Boolean, miseAJourDeFond: Boolean): Boolean = estTele && miseAJourDeFond

    /** Une mise à jour de listes peut-elle démarrer maintenant ? */
    fun miseAJourPermise(estTele: Boolean, miseAJourDeFond: Boolean, videoEnCours: Boolean): Boolean =
        !(tenirHorsVideo(estTele, miseAJourDeFond) && videoEnCours)

    /** Faut-il relancer un direct en attente depuis [enAttenteDepuisMs] (horloge du système, en ms) ? */
    fun doitRelancer(enAttenteDepuisMs: Long, maintenantMs: Long, relancesFaites: Int, relancesMax: Int): Boolean =
        maintenantMs - enAttenteDepuisMs >= ATTENTE_MAX_MS && relancesFaites < relancesMax
}
