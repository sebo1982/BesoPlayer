package be.sebo.besoplayer.util

import be.sebo.besoplayer.data.model.EpgProgram

/**
 * Ce que l'émission en cours du guide doit couvrir, selon ce que l'écran montre (26/11/2026).
 * Avant, l'émission en cours de toutes les chaînes de la liste (jusqu'à 2 000, une à deux demandes chacune) était
 * recalculée chaque minute, même pendant une vidéo en plein écran et même appli cachée : pointes de calcul à une minute
 * d'écart mesurées sur la Bravia le 19/11/2026.
 *
 * Rangées de la plus étroite à la plus large : la boucle du guide se réveille aussitôt quand la portée s'élargit.
 */
enum class PorteeGuide {
    /** Appli cachée (écran éteint, autre appli, télé sur une autre source) : rien à recalculer. */
    RIEN,
    /** Une vidéo occupe tout l'écran : seule sa chaîne compte (programme de la barre de lecture de la télé). */
    CHAINE_EN_COURS,
    /** Pas de vidéo, écran scindé de la télé, ou listes ouvertes par-dessus la vidéo. */
    LISTE
}

object RythmeGuide {

    /**
     * Portée du guide. [menuVisible] seul (sans [contenuMenuVisible]) = barre de lecture sur la vidéo : les listes ne
     * sont pas à l'écran (MainPlayerScreen et MainPlayerScreenTv ne les dessinent qu'avec le contenu du menu).
     */
    fun portee(
        appliVisible: Boolean,
        videoEnCours: Boolean,
        ecranScinde: Boolean,
        menuVisible: Boolean,
        contenuMenuVisible: Boolean
    ): PorteeGuide = when {
        !appliVisible -> PorteeGuide.RIEN
        !videoEnCours || ecranScinde || (menuVisible && contenuMenuVisible) -> PorteeGuide.LISTE
        else -> PorteeGuide.CHAINE_EN_COURS
    }

    /** Vrai si [nouvelle] couvre plus que [ancienne] : recalculer tout de suite, sans attendre la minute. */
    fun plusLarge(nouvelle: PorteeGuide, ancienne: PorteeGuide): Boolean = nouvelle.ordinal > ancienne.ordinal

    /**
     * Émission en cours de chaque chaîne demandée, à partir des émissions trouvées en une seule demande.
     * [resolus] : identifiant demandé -> identifiant résolu par le nom (EpgRepository.resolveChannelId).
     * Même règle qu'EpgRepository.getCurrentProgram : l'identifiant résolu d'abord, sinon l'identifiant tel quel ;
     * deux émissions en cours sur la même chaîne : celle qui a commencé la première (ordre de l'index de la table).
     */
    fun emissionsEnCours(resolus: Map<String, String>, trouvees: List<EpgProgram>): Map<String, EpgProgram> {
        if (resolus.isEmpty() || trouvees.isEmpty()) return emptyMap()
        val parChaine = HashMap<String, EpgProgram>()
        for (p in trouvees) {
            val deja = parChaine[p.channelId]
            if (deja == null || p.startTime < deja.startTime) parChaine[p.channelId] = p
        }
        val resultat = HashMap<String, EpgProgram>(resolus.size)
        for ((demande, resolu) in resolus) {
            (parChaine[resolu] ?: parChaine[demande])?.let { resultat[demande] = it }
        }
        return resultat
    }

    /**
     * Plein écran : remplace l'émission des seules chaînes [ids] (retirée si [nouveau] n'en a plus) et garde celle
     * des autres, pour que la liste ne revienne pas vide ; elle est recalculée dès qu'elle réapparaît.
     */
    fun remplacer(ancien: Map<String, EpgProgram>, ids: Set<String>, nouveau: Map<String, EpgProgram>): Map<String, EpgProgram> {
        val resultat = HashMap<String, EpgProgram>(ancien.size + nouveau.size)
        for ((id, p) in ancien) if (id !in ids) resultat[id] = p
        resultat.putAll(nouveau)
        return resultat
    }
}
