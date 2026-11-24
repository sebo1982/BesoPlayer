package be.sebo.besoplayer.util

/**
 * Règles de l'accès d'un compte Trakt (24/11/2026), d'après developer.trakt.tv/docs/authentication-oauth :
 *  - l'accès (access_token) vaut 7 jours ; « expires_in » fait foi, car Trakt l'a déjà changé
 *    (3 mois, puis 24 heures en mars 2025, puis 7 jours) ;
 *  - il se renouvelle par le code de renouvellement (refresh_token), À USAGE UNIQUE : l'ancien est invalidé
 *    aussitôt, il faut garder ceux de la réponse, et ne jamais lancer deux renouvellements à la fois ;
 *  - un renouvellement refusé (400 invalid_grant « session not found », connexions d'avant la migration de
 *    Trakt) impose de se reconnecter.
 * Avant : BesoPlayer ne renouvelait jamais ; une fois l'accès expiré, Trakt refusait tout (HTTP 401), même les
 * recherches, qui n'ont pourtant besoin que de la clé de l'appli, et plus rien n'était signalé, sans message.
 */
object AccesTrakt {

    /** On renouvelle une heure avant l'échéance. */
    const val MARGE_SECONDES = 3600L

    /** Échéance en secondes depuis 1970, ou null si la réponse ne donne pas de durée. */
    fun echeance(creeLe: Long?, valableSecondes: Long?, maintenantSecondes: Long): Long? {
        val duree = valableSecondes?.takeIf { it > 0 } ?: return null
        val debut = creeLe?.takeIf { it > 0 } ?: maintenantSecondes
        return debut + duree
    }

    /** Faut-il renouveler avant d'utiliser l'accès ? Échéance inconnue (connexion d'avant ce jour) : on attend un refus. */
    fun aRenouveler(echeance: Long?, maintenantSecondes: Long): Boolean =
        echeance != null && maintenantSecondes >= echeance - MARGE_SECONDES

    enum class Issue { RENOUVELE, PERDU, PLUS_TARD }

    /** Sens de la réponse de Trakt à une demande de renouvellement. */
    fun issue(codeHttp: Int): Issue = when (codeHttp) {
        in 200..299 -> Issue.RENOUVELE
        // Code de renouvellement mort ou connexion faite avec une autre clé : seule une reconnexion répare.
        400, 401 -> Issue.PERDU
        // Trop de demandes, panne de Trakt, clé de l'appli refusée… : on garde tout et on réessaiera.
        else -> Issue.PLUS_TARD
    }
}
