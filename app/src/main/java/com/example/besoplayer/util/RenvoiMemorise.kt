package com.example.besoplayer.util

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException

/*
 * Mémoire du renvoi pendant la lecture d'un film, d'un épisode ou d'un replay.
 *
 * Mesure du 21/11/2026 sur la Bravia (saut d'une minute dans un épisode) : le serveur du fournisseur renvoie
 * chaque demande vers le serveur du fichier, et le lecteur (Media3 1.9.4) repart de l'adresse d'origine à chaque
 * ouverture (démarrage, index du fichier, position de reprise, chaque saut) : un passage par le fournisseur de
 * plus à chaque fois. VLC et ffmpeg gardent l'adresse renvoyée pour la suite de la lecture ; on fait de même.
 * OkHttpDataSource.getUri() donne l'adresse finale après renvoi (code officiel 1.9.4 : response.request().url()).
 */

/** Ce qu'il faut retenir et décider, sans rien d'Android : testable seul (MemoireRenvoisTest). */
class MemoireRenvois(private val capacite: Int = 32) {

    private val adresses = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > capacite
    }

    // Adresses d'origine dont l'adresse renvoyée a été refusée une fois : plus d'essai pour cette lecture
    private val sansMemoire = HashSet<String>()

    @Synchronized
    fun connue(origine: String): String? = adresses[origine]

    @Synchronized
    private fun noter(origine: String, finale: String?) {
        if (finale.isNullOrBlank() || finale == origine || origine in sansMemoire) return
        adresses[origine] = finale
    }

    @Synchronized
    private fun refuser(origine: String) {
        adresses.remove(origine)
        sansMemoire.add(origine)
    }

    /**
     * Ouvre [origine] : d'abord par l'adresse renvoyée gardée en mémoire s'il y en a une. Si elle échoue (jeton
     * expiré, serveur changé), on la referme, on ne l'essaie plus pour cette lecture et on repasse par l'origine.
     * Une ouverture interrompue (saut suivant, arrêt) est transmise telle quelle, sans rien oublier.
     * Après une ouverture par l'origine, l'adresse finale est retenue.
     */
    fun <T> ouvrir(origine: String, ouvrirAdresse: (String) -> T, adresseFinale: () -> String?, refermer: () -> Unit): T {
        val memorisee = connue(origine)
        if (memorisee != null) {
            try {
                return ouvrirAdresse(memorisee)
            } catch (e: IOException) {
                if (e is InterruptedIOException || e.cause is InterruptedIOException) throw e
                try { refermer() } catch (_: Exception) {}
                refuser(origine)
            }
        }
        val resultat = ouvrirAdresse(origine)
        noter(origine, adresseFinale())
        return resultat
    }
}

/** Source de lecture qui passe par [MemoireRenvois] ; une par chargement, la mémoire est partagée par la lecture. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class RenvoiMemoriseDataSource(
    private val amont: DataSource,
    private val memoire: MemoireRenvois
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) = amont.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return amont.open(dataSpec)
        return memoire.ouvrir(
            origine = dataSpec.uri.toString(),
            ouvrirAdresse = { adresse ->
                if (adresse == dataSpec.uri.toString()) amont.open(dataSpec) else amont.open(dataSpec.withUri(Uri.parse(adresse)))
            },
            adresseFinale = { amont.uri?.toString() },
            refermer = { amont.close() }
        )
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = amont.read(buffer, offset, length)

    override fun getUri(): Uri? = amont.uri

    override fun getResponseHeaders(): Map<String, List<String>> = amont.responseHeaders

    override fun close() = amont.close()
}

/** Fabrique pour une lecture : une mémoire neuve, partagée par tous les chargements de cette lecture. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
object RenvoiMemorise {
    fun usine(amont: DataSource.Factory): DataSource.Factory {
        val memoire = MemoireRenvois()
        return DataSource.Factory { RenvoiMemoriseDataSource(amont.createDataSource(), memoire) }
    }
}
