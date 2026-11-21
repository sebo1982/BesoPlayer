package com.example.besoplayer.util

/*
 * État de lecture de la télé envoyé au téléphone (BesoLink, télécommande, widget, écran verrouillé).
 *
 * Mesure du 20/11/2026 sur la Bravia : 75 connexions en 3 minutes vers le téléphone, une neuve à chaque
 * envoi (toutes les 2 s en lecture, plus une réponse à chaque question du téléphone), et des envois sans fin
 * vers un téléphone absent ou dont BesoPlayer est fermé. Or le téléphone redemande l'état lui-même (toutes
 * les 3 s depuis l'écran télécommande, toutes les 5 s depuis le service de l'écran verrouillé) et fait
 * avancer la progression chaque seconde. La télé ne pousse donc plus que les changements, et seulement
 * vers un téléphone qui l'écoute. Les réponses aux questions du téléphone ne changent pas.
 *
 * Mesure du 21/11/2026, chaîne en lecture : 9 connexions par minute vers le téléphone au lieu de 25, mais le
 * téléphone, même verrouillé, questionnait encore la télé toutes les 5 s (une connexion pour la question, une
 * autre pour la réponse). Comme la télé prévient d'elle-même à chaque changement, ces questions ne servent plus
 * qu'à dire « j'écoute » et à rattraper un envoi perdu : elles sont espacées (voir RythmeBesoLink).
 */

/** Rythme et ports des échanges BesoLink entre le téléphone et la télé, réunis ici pour rester cohérents. */
object RythmeBesoLink {
    /** Téléphone, écran télécommande ouvert : une question toutes les 15 s (avant : 3 s), plus une à l'ouverture. */
    const val QUESTION_TELECOMMANDE_MS = 15_000L

    /** Téléphone, service de l'écran verrouillé, de la notification et du widget : une par minute (avant : 5 s). */
    const val QUESTION_ARRIERE_PLAN_MS = 60_000L

    /**
     * Télé : un téléphone reste « à l'écoute » pendant ce temps après son dernier message (avant : 20 s).
     * Deux questions d'arrière-plan et une marge : une question perdue ne coupe pas les envois de changements.
     */
    const val ECOUTE_TELE_MS = 2 * QUESTION_ARRIERE_PLAN_MS + 10_000L

    /**
     * Ports d'écoute, essayés dans l'ordre. 8080 d'abord (les versions d'avant n'en connaissent pas d'autre),
     * puis des ports de secours FIXES : sur la Bravia, VLC occupe 8080 en permanence (21/11/2026), et le repli
     * sur un port au hasard changeait à chaque redémarrage de BesoPlayer, alors que le téléphone garde le port
     * de la télé pour son écran verrouillé et son widget.
     */
    val PORTS_ECOUTE = listOf(8080, 8765, 18080)
}

/** Décide si l'état a assez changé pour être poussé sans attendre la prochaine question du téléphone. */
class DecisionEnvoiEtat(private val sautMs: Long = 5_000) {
    private var connu = false
    private var etat = 0
    private var enLecture = false
    private var element: String? = null
    private var position = 0L
    private var instant = 0L

    /** Note l'état envoyé au téléphone (poussé ou en réponse à sa question). */
    fun noter(etat: Int, enLecture: Boolean, element: String?, position: Long, instant: Long) {
        connu = true
        this.etat = etat
        this.enLecture = enLecture
        this.element = element
        this.position = position
        this.instant = instant
    }

    /**
     * Vrai si le téléphone doit être prévenu : rien d'envoyé encore, lecture ou pause, mise en mémoire,
     * autre chaîne ou vidéo, ou saut de position (la progression attendue avance seule pendant la lecture).
     */
    fun aChange(etat: Int, enLecture: Boolean, element: String?, position: Long, instant: Long): Boolean {
        if (!connu) return true
        if (etat != this.etat || enLecture != this.enLecture || element != this.element) return true
        val attendue = if (this.enLecture) this.position + (instant - this.instant) else this.position
        return kotlin.math.abs(position - attendue) > sautMs
    }
}

/**
 * Sait si un téléphone écoute encore la télé : il lui a écrit récemment (question d'état, ordre, touche),
 * et les derniers envois vers lui ont abouti. Appelée depuis plusieurs fils : méthodes synchronisées.
 */
class EcouteTelephone(private val fenetreMs: Long = RythmeBesoLink.ECOUTE_TELE_MS, private val echecsMax: Int = 2) {
    private var dernierMessage: Long? = null
    private var echecs = 0

    @Synchronized
    fun noterMessage(instant: Long) {
        dernierMessage = instant
        echecs = 0
    }

    @Synchronized
    fun noterSucces() {
        echecs = 0
    }

    @Synchronized
    fun noterEchec() {
        echecs++
    }

    @Synchronized
    fun aLEcoute(instant: Long): Boolean {
        val dernier = dernierMessage ?: return false
        return echecs < echecsMax && instant - dernier < fenetreMs
    }
}
