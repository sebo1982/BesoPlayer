package com.example.besoplayer.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Les travaux en cours, montrés en bas à droite avec la roue d'attente (« Chargement des dossiers SERIES... »).
 *
 * Jusqu'au 21/11/2026, une seule case de message, que chaque travail écrasait, et un drapeau « travail en cours »
 * que chacun allumait à la main mais qui ne s'éteignait que quand plus AUCUN travail ne tournait :
 * - « Chargement des dossiers SERIES... » restait affiché après le chargement, tant qu'une indexation tournait ;
 * - un travail qui oubliait de s'éteindre (flux envoyé au Chromecast) ou qui ne finissait jamais (connexion au
 *   serveur qui attendait sa propre fin) laissait le message pour toujours, sur le téléphone comme sur la TV.
 *
 * Ici, chaque travail reçoit un jeton et rend le sien à la fin : le message montré est celui du travail le plus
 * récent encore en cours, et tout s'efface quand il n'en reste plus. Deux travaux de même nom (deux essais de
 * lien qui se chevauchent) ne s'effacent pas l'un l'autre.
 */
class TravauxEnCours {

    private val enCours = LinkedHashMap<Long, String>()
    private var dernierJeton = 0L
    private var masquesJusqua = 0L

    private val _actif = MutableStateFlow(false)
    /** Vrai tant qu'un travail visible tourne. */
    val actif: StateFlow<Boolean> = _actif.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    /** Message du travail visible le plus récent, ou null. */
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Commence un travail ; le jeton rendu se passe à [terminer], dans un finally. */
    @Synchronized
    fun commencer(message: String): Long {
        val jeton = ++dernierJeton
        enCours[jeton] = message
        publier()
        return jeton
    }

    /** Change le texte d'un travail encore en cours (sans effet s'il est fini). */
    @Synchronized
    fun changerMessage(jeton: Long, message: String) {
        if (!enCours.containsKey(jeton)) return
        enCours[jeton] = message
        publier()
    }

    /** Termine un travail. Sans effet si ce jeton est déjà rendu. */
    @Synchronized
    fun terminer(jeton: Long) {
        if (enCours.remove(jeton) != null) publier()
    }

    /** Croix de la carte : cache les travaux actuels ; un travail commencé ensuite se montre de nouveau. */
    @Synchronized
    fun masquer() {
        masquesJusqua = dernierJeton
        publier()
    }

    /** Nombre de travaux qui tournent, montrés ou non (pour les tests et le journal). */
    @Synchronized
    fun nombre(): Int = enCours.size

    /** Fait [bloc] comme un travail montré avec [message] ; le travail se termine même en cas d'erreur. */
    inline fun <T> pendant(message: String, bloc: () -> T): T {
        val jeton = commencer(message)
        try {
            return bloc()
        } finally {
            terminer(jeton)
        }
    }

    private fun publier() {
        // Jetons croissants et table dans l'ordre d'arrivée : le dernier visible est le plus récent.
        val texte = enCours.entries.lastOrNull { it.key > masquesJusqua }?.value
        _message.value = texte
        _actif.value = texte != null
    }
}
