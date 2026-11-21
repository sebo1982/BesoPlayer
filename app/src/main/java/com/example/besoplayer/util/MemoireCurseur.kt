package com.example.besoplayer.util

/**
 * Mémoire du curseur (focus) d'un écran de la télé : les éléments affichés s'y inscrivent sous une clé,
 * et elle retient le dernier qui a eu le curseur.
 *
 * 21/11/2026, Sébastien : « quand tu es sur le menu et que tu vas sur les items, il repasse toujours par le
 * premier item (historique) avant de se rendre sur le dernier item où l'on était ». CAUSE : en entrant dans
 * un écran, Compose pose d'abord le curseur sur l'élément en haut à gauche (la première carte de « Dernières
 * chaînes », un bouton de l'en-tête…), puis la règle d'entrée de l'écran le déplaçait UN INSTANT PLUS TARD
 * (scope.launch, défilement de la liste). Avec cette mémoire, la règle d'entrée demande la bonne cible tout de
 * suite, et Compose abandonne l'élément qu'il visait, qui ne s'allume jamais.
 *
 * Logique pure (sans Compose) : la cible [C] est le nœud de l'élément (ui/components/MemoireCurseurModifier.kt)
 * dans l'application, et un faux objet dans les tests.
 */
class MemoireCurseur<C : Any> {

    private val cibles = HashMap<String, C>()

    /** Clé du dernier élément qui a eu le curseur, ou null. */
    var derniere: String? = null
        private set

    fun inscrire(cle: String, cible: C) {
        cibles[cle] = cible
    }

    /** Retire [cible] seulement si c'est bien elle qui est inscrite sous [cle] (un élément recomposé l'a peut-être remplacée). */
    fun desinscrire(cle: String, cible: C) {
        if (cibles[cle] === cible) cibles.remove(cle)
    }

    fun noter(cle: String) {
        derniere = cle
    }

    fun oublier() {
        derniere = null
    }

    fun estInscrite(cle: String): Boolean = cibles.containsKey(cle)

    /** Vrai si au moins un élément est inscrit en dehors de [sauf] (par exemple : des cartes, pas seulement l'en-tête). */
    fun aDesElementsHors(sauf: Set<String>): Boolean = cibles.keys.any { it !in sauf }

    /**
     * Remet le curseur sur l'élément [cle] (par défaut le dernier) s'il est inscrit : [demander] dit s'il l'a pris.
     * Une demande qui échoue (élément plus affiché) répond faux, sans exception.
     */
    fun restaurer(cle: String? = derniere, demander: (C) -> Boolean): Boolean {
        val cible = cle?.let { cibles[it] } ?: return false
        return try { demander(cible) } catch (_: Exception) { false }
    }
}

/**
 * Garde-fou de la redirection différée d'un écran de liste (ChannelListScreen) : quand la cible n'est pas encore
 * affichée, l'écran la fait défiler puis la demande un peu plus tard, en laissant le curseur où il est (le menu).
 * MainPlayerScreenTv redemande l'entrée toutes les 100 ms tant que le curseur n'est pas arrivé : on ne relance
 * pas un défilement déjà en cours, et au-delà de [delaiMs] on laisse Compose choisir l'élément, comme avant,
 * pour qu'une cible introuvable ne retienne jamais le curseur sur le menu.
 */
class EntreeDifferee(private val delaiMs: Long = 800L) {

    enum class Decision {
        /** Lancer le défilement vers la cible et retenir le curseur où il est. */
        LANCER,
        /** Un défilement vers cette cible est en route : retenir le curseur, sans le relancer. */
        ATTENDRE,
        /** Trop long : laisser Compose poser le curseur. */
        LAISSER
    }

    private var cible: String? = null
    private var depuis = 0L

    /**
     * La réponse LAISSER dure (jusqu'à 4 fois [delaiMs]) : la règle d'entrée peut être appelée deux fois pour une
     * même entrée (groupe de l'écran, puis liste), et la seconde ne doit pas relancer une attente.
     * Une nouvelle entrée bien plus tard repart de zéro.
     */
    fun decider(cle: String, maintenant: Long): Decision {
        if (cible != cle || maintenant - depuis >= 4 * delaiMs) {
            cible = cle
            depuis = maintenant
            return Decision.LANCER
        }
        return if (maintenant - depuis < delaiMs) Decision.ATTENDRE else Decision.LAISSER
    }

    /** À appeler quand la cible a pris le curseur. */
    fun terminer() {
        cible = null
    }
}
