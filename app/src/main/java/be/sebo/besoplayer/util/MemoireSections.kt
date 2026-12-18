package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.M3UAccount

/**
 * Ce que l'appli garde de chaque section (Chaînes, Films, Séries…) et quand elle y touche.
 *
 * sebo1982, 25/11/2026 : « lorsque je regarde une chaîne/films/séries et que je reviens en arrière, je perds bien
 * souvent la liste des items dans la section dans laquelle je me trouvais. Je dois revenir en arrière et recliquer
 * dessus afin de la récupérer » (constaté dans l'émulateur Android de son PC). Le code avait cinq façons de la perdre :
 * 1. Android prévient l'appli à CHAQUE passage en arrière-plan (niveau « interface cachée ») : elle vidait alors la
 *    liste affichée en laissant la catégorie « ouverte » (titre en haut, liste vide). Écran verrouillé, autre appli…
 * 2. Avec plusieurs comptes actifs, passer d'une section à une autre (Chaînes, Films, Séries, Guide, Accueil)
 *    refermait la catégorie de la section quittée AVANT de la mémoriser, et repliait le compte ouvert.
 * 3. Chaque mise à jour d'un compte en base (date d'indexation, échéance) remettait la vue « toutes les sources ».
 * 4. Une indexation repartait d'une copie ancienne du compte et effaçait la date de la précédente : les chaînes des
 *    comptes Xtream étaient retéléchargées toutes les 15 minutes (journal de l'émulateur : Prime et king à 22:07,
 *    puis de nouveau à 22:25), avec chaque fois une mise à jour du compte (point 3).
 * 5. Le rechargement d'un compte M3U ou Enigma remplaçait la liste affichée, même quand c'était celle d'un autre compte.
 */
object MemoireSections {

    // Niveaux d'Android (ComponentCallbacks2), recopiés ici pour que les règles se testent sur l'ordinateur
    const val NIVEAU_EN_COURS_CRITIQUE = 15 // TRIM_MEMORY_RUNNING_CRITICAL : l'appli tourne, la mémoire manque
    const val NIVEAU_INTERFACE_CACHEE = 20  // TRIM_MEMORY_UI_HIDDEN : envoyé à chaque passage en arrière-plan
    const val NIVEAU_ARRIERE_PLAN = 40      // TRIM_MEMORY_BACKGROUND : l'appli est en arrière-plan, Android trie

    /**
     * Vider les grandes mémoires (index complets des comptes, catégories déjà ouvertes) : seulement sous une vraie
     * pression, plus au simple passage en arrière-plan (avant, dès le niveau 15, donc aussi à 20 à chaque fois).
     * La liste affichée, elle, n'est plus jamais vidée (voir PlayerViewModel.clearMemoryCaches).
     */
    fun viderSurNiveau(niveau: Int): Boolean =
        niveau == NIVEAU_EN_COURS_CRITIQUE || niveau >= NIVEAU_ARRIERE_PLAN

    /** Marge au-dessus du seuil « mémoire basse » d'Android en deçà de laquelle l'avis est pris au sérieux. */
    const val MARGE_ALERTE = 3

    /**
     * Avis « mémoire basse » d'Android (onLowMemory) : vider seulement si la mémoire manque vraiment (17/12/2026).
     * L'émulateur Android de Windows ferme toutes les applis en arrière-plan toutes les 10 minutes (interface système de
     * Microsoft : « CommonHelper : Killing all background processes ») ; Android envoie alors cet avis à chaque appli,
     * même à celle qu'on regarde et avec 4,7 Go libres sur 6 (seuil 221 Mo) : BesoPlayer vidait ses listes et ses fiches
     * toutes les 10 minutes pendant la lecture (fiche d'une série vide à la fin d'un épisode, util/FicheGardee).
     * [memoireBasse], [disponibleOctets], [seuilOctets] : ActivityManager.MemoryInfo (lowMemory, availMem, threshold).
     * Seuil inconnu : on vide, comme avant.
     */
    fun viderSurAlerte(memoireBasse: Boolean, disponibleOctets: Long, seuilOctets: Long): Boolean =
        memoireBasse || seuilOctets <= 0L || disponibleOctets < seuilOctets * MARGE_ALERTE

    enum class Arrivee {
        /** La section a déjà été vue : elle revient telle qu'elle a été laissée (catégorie, compte ouvert…). */
        RESTAURER,
        /** Première visite avec plusieurs comptes : la vue « toutes les sources ». */
        RACINE_DES_COMPTES,
        /** Première visite, un seul compte (ou écran sans comptes) : vide, chargé ensuite. */
        ORDINAIRE
    }

    /** Ce qu'on montre en arrivant dans une section (navigateTo), une fois la section quittée mémorisée telle quelle. */
    fun arrivee(dejaVisitee: Boolean, plusieursComptes: Boolean, ecranDeContenu: Boolean): Arrivee = when {
        dejaVisitee -> Arrivee.RESTAURER
        plusieursComptes && ecranDeContenu -> Arrivee.RACINE_DES_COMPTES
        else -> Arrivee.ORDINAIRE
    }

    enum class Fusion { ACTIVER, DESACTIVER, GARDER }

    /**
     * Vue « toutes les sources » après une nouvelle liste de comptes actifs (base de données) : on ne la remet que
     * quand le NOMBRE de comptes actifs change (démarrage, compte activé ou désactivé), plus à chaque mise à jour d'un
     * compte (date d'indexation, échéance, groupes cachés).
     */
    fun fusionApresComptes(nombreAvant: Int?, nombreApres: Int): Fusion = when {
        nombreApres <= 1 -> Fusion.DESACTIVER
        nombreAvant == null || nombreAvant != nombreApres -> Fusion.ACTIVER
        else -> Fusion.GARDER
    }

    /** Le compte avec la date d'indexation du type donné. Toujours appliqué au compte RELU en base (point 4). */
    fun avecIndexation(compte: M3UAccount, type: String, instant: Long): M3UAccount = when (type) {
        "live" -> compte.copy(lastIndexedLive = instant)
        "vod" -> compte.copy(lastIndexedVod = instant)
        "series" -> compte.copy(lastIndexedSeries = instant)
        else -> compte
    }

    /**
     * Une liste M3U qui vient d'être lue (disque ou réseau) remplace la liste affichée seulement si c'est celle du
     * compte affiché. Un compte par dossiers (Xtream, Stalker, Enigma par enigma2.php) affiche ses catégories, jamais
     * sa liste M3U complète. Sans compte (adresse ouverte directement) : comme avant.
     */
    fun remplacerListeAffichee(compteRecharge: Long?, compteAffiche: Long?, compteParDossiers: Boolean): Boolean = when {
        compteRecharge == null -> true
        compteParDossiers -> false
        else -> compteRecharge == compteAffiche
    }
}
