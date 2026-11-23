package be.sebo.besoplayer.util

import java.security.MessageDigest

/**
 * Clés de services intégrées à BesoPlayer à la construction : Trakt (identifiant client et secret client)
 * et TheMovieDB (clé d'API v3).
 *
 * Elles ne sont jamais écrites dans le projet ni sur GitHub. La construction les lit dans les réglages Gradle
 * de l'utilisateur (gradle.properties du dossier .gradle, ou variables d'environnement ORG_GRADLE_PROJECT_...) :
 *   BESOPLAYER_TRAKT_CLIENT_ID, BESOPLAYER_TRAKT_CLIENT_SECRET, BESOPLAYER_TMDB_API_KEY
 * et les range dans BuildConfig sous une forme brouillée : chaque octet mélangé à une empreinte SHA-256 propre
 * à chaque clé, écrit en hexadécimal. Elles n'apparaissent donc en clair ni dans les fichiers produits ni dans
 * l'APK ; elles ne sont remises en clair qu'ici, en mémoire, au moment de servir.
 *
 * Ce brouillage décourage les outils qui fouillent les APK à la recherche de clés. Il n'arrête pas une
 * personne déterminée qui démonte l'appli : c'est le cas de toute appli qui parle à ces services sans
 * serveur intermédiaire.
 *
 * L'algorithme doit rester identique à masquerCle() de app/build.gradle.kts (vérifié par CleIntegreeTest).
 */
object CleIntegree {
    const val SEL_TRAKT_ID = "trakt/id"
    const val SEL_TRAKT_SECRET = "trakt/secret"
    const val SEL_TMDB = "tmdb"

    private val HEX = "0123456789abcdef".toCharArray()

    private fun masque(sel: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest("be.sebo.besoplayer/$sel".toByteArray(Charsets.UTF_8))

    /** Brouille une valeur, comme la construction (sert aux tests). Vide si la valeur est vide. */
    fun brouiller(valeur: String?, sel: String): String {
        val v = valeur?.trim().orEmpty()
        if (v.isEmpty()) return ""
        val m = masque(sel)
        val octets = v.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder(octets.size * 2)
        for (i in octets.indices) {
            val x = (octets[i].toInt() xor m[i % m.size].toInt()) and 0xff
            sb.append(HEX[x shr 4]).append(HEX[x and 0x0f])
        }
        return sb.toString()
    }

    /** Remet en clair une valeur brouillée ; null si elle est vide ou abîmée. */
    fun lire(brouillee: String?, sel: String): String? {
        val b = brouillee?.trim().orEmpty()
        if (b.isEmpty() || b.length % 2 != 0) return null
        val m = masque(sel)
        val octets = ByteArray(b.length / 2)
        for (i in octets.indices) {
            val hi = Character.digit(b[2 * i], 16)
            val lo = Character.digit(b[2 * i + 1], 16)
            if (hi < 0 || lo < 0) return null
            octets[i] = (((hi shl 4) or lo) xor (m[i % m.size].toInt() and 0xff)).toByte()
        }
        return String(octets, Charsets.UTF_8).takeIf { it.isNotBlank() }
    }

    /** Identifiant et secret Trakt intégrés, seulement s'ils sont présents et lisibles tous les deux. */
    fun trakt(idBrouille: String?, secretBrouille: String?): Pair<String, String>? {
        val id = lire(idBrouille, SEL_TRAKT_ID) ?: return null
        val secret = lire(secretBrouille, SEL_TRAKT_SECRET) ?: return null
        return id to secret
    }

    /** Clé TheMovieDB intégrée, si elle est présente et lisible. */
    fun tmdb(cleBrouillee: String?): String? = lire(cleBrouillee, SEL_TMDB)
}
