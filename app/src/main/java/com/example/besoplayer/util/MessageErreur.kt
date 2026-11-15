package com.example.besoplayer.util

import androidx.media3.common.PlaybackException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Messages d'erreur clairs, en français, pour l'écran.
 *
 * - Ne recopie jamais le texte brut d'une erreur réseau : il est souvent en anglais et peut contenir
 *   l'adresse complète du flux ou du portail, donc les identifiants du fournisseur.
 * - Une annulation (on change d'écran ou de chaîne) n'est pas une erreur : voir [estAnnulation].
 */
object MessageErreur {

    private const val REPONSE_ILLISIBLE =
        "Réponse du fournisseur illisible. Vérifie l'adresse et le port : le serveur a peut-être renvoyé une page web."
    private const val DELAI_DEPASSE = "Le serveur ne répond pas (délai dépassé)."

    /** Vrai si la tâche a été annulée (changement d'écran, de chaîne…) : rien à montrer. */
    fun estAnnulation(e: Throwable?): Boolean =
        e is CancellationException && e !is TimeoutCancellationException

    /** Message court et clair pour l'utilisateur, jamais vide, sans adresse ni identifiant. */
    fun pour(e: Throwable?): String {
        if (e == null) return "Erreur inconnue."
        if (estAnnulation(e)) return "Opération interrompue."
        codeHttp(e)?.let { return http(it) }
        var c: Throwable? = e
        var profondeur = 0
        while (c != null && profondeur < 8) {
            messageConnu(c)?.let { return it }
            c = c.cause
            profondeur++
        }
        return messageApplication(e) ?: "Erreur inattendue (${e.javaClass.simpleName})."
    }

    /** Message pour une réponse HTTP refusée. */
    fun http(code: Int): String = when (code) {
        400 -> "Demande refusée par le serveur (code 400)."
        401 -> "Identifiants refusés par le fournisseur (code 401)."
        403 -> "Accès refusé par le fournisseur : abonnement expiré, trop d'appareils connectés ou adresse bloquée (code 403)."
        404 -> "Introuvable chez le fournisseur (code 404)."
        407 -> "Le proxy demande une identification (code 407)."
        408 -> "Le serveur ne répond pas (délai dépassé, code 408)."
        429 -> "Trop de demandes : le fournisseur limite l'accès, réessaie dans un moment (code 429)."
        in 500..599 -> "Serveur du fournisseur en panne ou surchargé (code $code)."
        else -> "Réponse inattendue du serveur (code $code)."
    }

    /** Message pour une erreur du lecteur (Media3), avec le code HTTP s'il est connu. */
    fun lecture(codeErreur: Int, codeHttp: Int?): String {
        if (codeHttp != null) return http(codeHttp)
        return when (codeErreur) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "Connexion au flux impossible. Vérifie la connexion internet."
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "Le serveur du flux ne répond pas (délai dépassé)."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Le serveur a refusé le flux."
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ->
                "Le serveur a renvoyé autre chose qu'une vidéo (une page web ou un message)."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Fichier introuvable."
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Accès au fichier refusé."
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
                "Android refuse ce flux non chiffré (adresse en http)."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> "Flux abîmé ou illisible."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "Format de flux non pris en charge."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED -> "Le décodeur de l'appareil n'a pas pu démarrer."
            PlaybackException.ERROR_CODE_DECODING_FAILED -> "Erreur de décodage pendant la lecture."
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                "Vidéo trop lourde pour cet appareil (définition ou débit)."
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "Format vidéo ou audio non pris en charge par cet appareil."
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "Le son n'a pas pu démarrer."
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "Le direct a pris trop d'avance sur la lecture."
            PlaybackException.ERROR_CODE_TIMEOUT -> "L'appareil a mis trop de temps à répondre."
            in 6000..6999 -> "Flux protégé contre la copie (DRM), illisible ici."
            else -> "Lecture impossible (code $codeErreur)."
        }
    }

    /** Code HTTP d'une erreur (Retrofit, Media3 ou message « HTTP 404 … »), en remontant les causes. */
    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    fun codeHttp(e: Throwable): Int? {
        var c: Throwable? = e
        var profondeur = 0
        while (c != null && profondeur < 8) {
            when (c) {
                is retrofit2.HttpException -> return c.code()
                is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException -> return c.responseCode
            }
            val msg = c.message.orEmpty()
            if (msg.startsWith("HTTP ")) {
                val code = msg.substring(5).takeWhile { it.isDigit() }.toIntOrNull()
                if (code != null && code in 100..599) return code
            }
            c = c.cause
            profondeur++
        }
        return null
    }

    // --- Interne ---

    private fun messageConnu(c: Throwable): String? = when (c) {
        is TimeoutCancellationException -> DELAI_DEPASSE
        is java.net.UnknownHostException ->
            "Adresse du serveur introuvable. Vérifie l'adresse et la connexion internet."
        is java.net.SocketTimeoutException -> DELAI_DEPASSE
        is java.net.ConnectException, is java.net.NoRouteToHostException ->
            "Connexion au serveur impossible : il est éteint, injoignable, ou l'adresse est fausse."
        is javax.net.ssl.SSLHandshakeException, is java.security.cert.CertificateException ->
            "Connexion sécurisée refusée : le certificat du serveur n'est pas reconnu."
        is javax.net.ssl.SSLException -> "Connexion sécurisée interrompue."
        is com.google.gson.JsonParseException, is com.google.gson.stream.MalformedJsonException -> REPONSE_ILLISIBLE
        is java.io.FileNotFoundException -> "Fichier ou adresse introuvable."
        is java.io.EOFException -> "Réponse du serveur coupée avant la fin."
        is SecurityException -> "Accès refusé par Android (autorisation manquante)."
        is OutOfMemoryError -> "Mémoire insuffisante pour cette liste."
        else -> when {
            c is java.io.InterruptedIOException && c.message?.contains("timeout", ignoreCase = true) == true ->
                DELAI_DEPASSE
            c.javaClass.name.endsWith("XmlPullParserException") ->
                "Liste illisible : le fichier n'a pas le format attendu."
            c is IllegalStateException && c.message?.contains("Expected BEGIN_") == true -> REPONSE_ILLISIBLE
            else -> null
        }
    }

    /**
     * Message écrit par l'appli elle-même (« Adresse MAC manquante… ») : gardé s'il ne contient
     * aucune adresse ; les quelques messages anglais connus sont traduits.
     */
    private fun messageApplication(e: Throwable): String? {
        val brut = e.message?.trim().orEmpty()
        if (brut.isEmpty()) return null
        val generique = e.javaClass == Exception::class.java ||
            e.javaClass == IllegalStateException::class.java ||
            e.javaClass == IllegalArgumentException::class.java ||
            e.javaClass == java.io.IOException::class.java
        if (!generique) return null
        return when {
            brut.startsWith("Handshake failed", ignoreCase = true) ->
                "Le portail n'a pas accepté la connexion. Vérifie l'adresse MAC et l'adresse du portail."
            brut.startsWith("Parsing failed", ignoreCase = true) -> REPONSE_ILLISIBLE
            brut.startsWith("Failed after", ignoreCase = true) ->
                "Le fournisseur ne répond pas, même après plusieurs essais."
            brut.equals("Canceled", ignoreCase = true) || brut.equals("Cancelled", ignoreCase = true) ->
                "Opération interrompue."
            brut.contains("://") || brut.length > 160 -> null
            else -> CrashJournal.masquer(brut)
        }
    }
}
