package be.sebo.besoplayer.util

/**
 * Télé : la touche Retour referme d'abord le serveur déplié dans la liste des sources (Chaînes, Films, Séries avec
 * plusieurs comptes actifs), avant d'aller plus loin (menu de gauche, écran précédent).
 *
 * Sébastien, 07/12/2026 : « l'appui retour sur un dossier de chaînes revient en arrière, serait-il possible d'ajouter
 * un appui retour pour fermer la liste d'un serveur avant qu'un autre appui retour ne dirige vers le menu latéral ».
 * Avant : dossier -> liste des sources, serveur toujours déplié -> menu de gauche.
 * Maintenant : dossier -> liste des sources -> serveur refermé, curseur sur sa ligne -> menu de gauche.
 *
 * Seulement quand le curseur est dans la liste : depuis le menu de gauche, le Retour garde son effet habituel.
 * Le téléphone n'est pas concerné. Fonctions pures, testées dans RetourServeurTest.
 */
object RetourServeur {

    /** Identifiant de la ligne d'un serveur dans la liste des sources (PlayerViewModel.filteredPlaylist). */
    fun ligne(compte: Long): String = "folder_account_root_$compte"

    /**
     * Le serveur à refermer au Retour, ou null si le Retour suit son chemin habituel.
     * @param ecranDesSources Chaînes, Films ou Séries (les seuls à montrer la liste des sources)
     * @param vueDesSources la liste montre les serveurs (pas un seul compte)
     * @param recherche une recherche est tapée (la liste montre ses résultats, pas les serveurs)
     * @param curseurDansLaListe le curseur est dans le contenu, pas dans le menu de gauche
     * @param deplie le serveur déplié, s'il y en a un
     */
    fun aRefermer(
        estTele: Boolean,
        ecranDesSources: Boolean,
        dansUnDossier: Boolean,
        vueDesSources: Boolean,
        plusieursComptes: Boolean,
        recherche: Boolean,
        curseurDansLaListe: Boolean,
        deplie: Long?
    ): Long? {
        if (!estTele || !ecranDesSources || dansUnDossier || !vueDesSources || !plusieursComptes) return null
        if (recherche || !curseurDansLaListe) return null
        return deplie
    }
}
