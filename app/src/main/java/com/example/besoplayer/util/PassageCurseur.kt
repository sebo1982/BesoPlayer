package com.example.besoplayer.util

import com.example.besoplayer.viewmodel.Screen
import kotlinx.coroutines.delay

/**
 * Passage du curseur (focus) de la télé entre le menu de gauche et le contenu.
 *
 * 21/11/2026, constaté sur la Bravia (photos d'écran et journal après chaque touche) :
 * - flèche droite depuis le menu, ou OK sur une entrée du menu : le curseur ne se posait sur aucun élément.
 *   CAUSE PROUVÉE : dans MainPlayerScreenTv, la zone de contenu portait focusProperties { canFocus = !recherche && !fiche }.
 *   Les propriétés d'un parent s'appliquent après celles du focusGroup de l'écran enfant : canFocus = vrai rendait
 *   le cadre de l'écran (HomeDashboard, ChannelListScreen…) lui-même sélectionnable, et il prenait le curseur à la
 *   place de ses éléments, sans aucune surbrillance. Corrigé en « if (recherche || fiche) canFocus = false ».
 * - flèche gauche depuis le contenu : le curseur sautait sur l'entrée du menu à la même hauteur (« Films »)
 *   au lieu de l'entrée ouverte (« Séries »).
 * Ici : passage vérifié et borné vers le contenu (1,5 s au plus), retour sur l'entrée ouverte vers la gauche,
 * et filets de sécurité dans MainPlayerScreenTv (curseur retombé sur la racine, ou sans élément visible).
 * 21/11/2026 après-midi : le retour vers la gauche passait d'abord par une entrée intermédiaire (celle à la même
 * hauteur, ou « Accueil » visé par les écrans), corrigée 60 ms plus tard. Le menu a maintenant une règle d'entrée
 * (onEnter) qui pose le curseur directement sur [entreeDeRetour].
 */
object PassageCurseur {

    const val ESSAIS = 15
    const val PAS_MS = 100L

    /** Entrées du menu de gauche, dans l'ordre de l'écran. */
    val ENTREES = listOf(Screen.HOME, Screen.CHANNELS, Screen.MOVIES, Screen.SERIES, Screen.RADIO, Screen.ACCOUNTS, Screen.SETTINGS)

    /** Entrée du menu qui correspond à l'écran ouvert (le guide dépend des chaînes ; le reste de l'accueil). */
    fun entreeDuMenu(ecran: Screen): Screen = when (ecran) {
        in ENTREES -> ecran
        Screen.EPG_GUIDE -> Screen.CHANNELS
        else -> Screen.HOME
    }

    /**
     * Entrée du menu où revient le curseur quand il quitte le contenu vers la gauche (Sébastien, 21/11/2026 :
     * « il devrait se rendre directement vers le dernier icône de menu où on se trouvait ») : la dernière entrée
     * qui a eu le curseur, si l'écran ouvert n'a pas changé depuis ; sinon l'entrée de l'écran ouvert
     * (écran changé par OK sur une entrée, par le retour ou depuis le contenu).
     */
    fun entreeDeRetour(ouvert: Screen, derniere: Screen?, ouvertAlors: Screen?): Screen =
        if (derniere != null && derniere in ENTREES && ouvertAlors == ouvert) derniere else entreeDuMenu(ouvert)

    /**
     * Demande le focus tant que [aLeFocus] est faux, [essais] fois au plus, toutes les [pasMs] ms.
     * Une demande qui échoue (élément pas encore affiché) n'arrête pas les suivantes.
     * @return vrai si le focus a fini par être pris.
     */
    suspend fun insister(
        aLeFocus: () -> Boolean,
        demander: () -> Unit,
        essais: Int = ESSAIS,
        pasMs: Long = PAS_MS
    ): Boolean {
        repeat(essais) {
            if (aLeFocus()) return true
            try { demander() } catch (_: Exception) {}
            delay(pasMs)
        }
        return aLeFocus()
    }
}

/** Le contenu a-t-il le focus ? Tenu par onFocusChanged (hasFocus), lu sans attendre une recomposition. */
class EtatFocus {
    @Volatile var actif: Boolean = false
    /** L'élément qui a le curseur a une position à l'écran (onFocusedBoundsChanged). */
    @Volatile var visible: Boolean = false
}

/** Entrée du menu de gauche qui a le curseur (null si aucune), et la dernière qui l'a eu. */
class EntreeFocalisee {
    @Volatile var ecran: Screen? = null
    /** Dernière entrée qui a eu le curseur, et l'écran ouvert à ce moment-là (voir PassageCurseur.entreeDeRetour). */
    @Volatile var derniere: Screen? = null
        private set
    @Volatile var ouvertAlors: Screen? = null
        private set

    fun prise(entree: Screen, ouvert: Screen) {
        ecran = entree
        derniere = entree
        ouvertAlors = ouvert
    }

    fun quittee(entree: Screen) {
        if (ecran == entree) ecran = null
    }

    /** Entrée où le curseur doit revenir dans le menu, l'écran [ouvert] étant celui affiché maintenant. */
    fun retour(ouvert: Screen): Screen = PassageCurseur.entreeDeRetour(ouvert, derniere, ouvertAlors)
}
