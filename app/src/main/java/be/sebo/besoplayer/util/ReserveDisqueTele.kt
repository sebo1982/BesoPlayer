package be.sebo.besoplayer.util

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet

/*
 * Branchement de util/ReserveDisque au lecteur de la télé (13/12/2026, lot reserve-disque).
 * Films, épisodes et replays lus par fichier sur la télé seulement (PlayerViewModel) ; directs, HLS, fichiers locaux
 * et téléphone : inchangés. La demande au serveur reste celle du lecteur (en-têtes, mémoire du renvoi du
 * fournisseur, util/RenvoiMemorise) : seule sa position change.
 */

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
object ReserveDisqueTele {
    private const val TAG = "ReserveDisque"

    @Volatile private var courante: ReserveDisque? = null
    /** Taille du fichier de la réserve qu'on vient de libérer : sa place revient à la suivante. */
    @Volatile private var tailleLiberee = 0L

    /**
     * Source de lecture avec réserve sur le stockage pour [source] ; [amont] si la place manque.
     * Une réserve par lecture : la précédente doit avoir été libérée ([liberer]).
     */
    fun usine(context: Context, amont: DataSource.Factory, source: Uri): DataSource.Factory {
        val dossier = File(context.cacheDir, "reserve-lecture")
        val libre = try {
            dossier.mkdirs()
            dossier.listFiles()?.forEach { it.delete() }
            dossier.usableSpace + tailleLiberee
        } catch (e: Exception) {
            0L
        }
        tailleLiberee = 0L
        val capacite = ReserveDisqueRegles.capacite(libre)
        if (capacite <= 0) {
            noter("Réserve sur le stockage : pas assez de place (${libre / ReserveDisqueRegles.MO} Mo libres), lecture comme avant")
            return amont
        }
        val partage = Partage(amont)
        val reserve = ReserveDisque(
            nouvelleConnexion = { partage.connexion() },
            fichier = File(dossier, "reserve-${System.nanoTime()}.bin"),
            capacite = capacite,
            journal = ::noter
        )
        courante = reserve
        ReserveDisqueRegles.dureeCouranteMs = -1L
        noter("Réserve sur le stockage : jusqu'à ${capacite / ReserveDisqueRegles.MO} Mo pour cette vidéo")
        return DataSource.Factory { LecteurReserve(reserve, partage, source, amont) }
    }

    /** Arrête la réserve en cours, sans attendre (fil principal) : nouvelle vidéo, direct, fermeture. */
    fun liberer() {
        val r = courante ?: return
        courante = null
        tailleLiberee = r.capacite
        r.liberer()
    }

    /** Pour la boîte noire : avance en octets, en secondes (-1 si inconnue) et connexions de la minute. */
    fun bilan(): Triple<Long, Long, Int>? {
        val r = courante ?: return null
        val octets = r.avanceOctets()
        val secondes = ReserveDisqueRegles.secondes(octets, r.longueur(), ReserveDisqueRegles.dureeCouranteMs)
        return Triple(octets, secondes, r.connexionsDepuisDernierBilan())
    }

    private fun noter(texte: String) {
        Log.w(TAG, texte)
        BoiteNoire.evenement(texte)
    }

    /** Ce que les connexions d'une réserve partagent : la demande du lecteur, ses écouteurs, la réponse du serveur. */
    private class Partage(private val amont: DataSource.Factory) {
        @Volatile var gabarit: DataSpec? = null
        @Volatile var enTetes: Map<String, List<String>> = emptyMap()
        @Volatile var adresse: Uri? = null
        val ecouteurs = CopyOnWriteArraySet<TransferListener>()

        fun connexion(): ConnexionAmont = object : ConnexionAmont {
            private val ds = amont.createDataSource().also { d -> ecouteurs.forEach { d.addTransferListener(it) } }

            override fun ouvrir(position: Long): Long {
                val g = gabarit ?: throw IOException("demande du lecteur inconnue")
                val reste = ds.open(g.buildUpon().setPosition(position).setLength(C.LENGTH_UNSET.toLong()).build())
                enTetes = ds.responseHeaders
                adresse = ds.uri
                return if (reste == C.LENGTH_UNSET.toLong()) -1L else reste
            }

            override fun lire(tampon: ByteArray, decalage: Int, longueur: Int): Int {
                val n = ds.read(tampon, decalage, longueur)
                return if (n == C.RESULT_END_OF_INPUT) -1 else n
            }

            override fun fermer() = ds.close()
        }
    }

    /** La source que voit le lecteur : elle lit la réserve, jamais le serveur (sauf une autre adresse que la vidéo). */
    private class LecteurReserve(
        reserve: ReserveDisque,
        private val partage: Partage,
        private val source: Uri,
        private val amont: DataSource.Factory
    ) : DataSource {
        private val lecture = reserve.lecteur()
        private var direct: DataSource? = null
        private var ouverte = false

        override fun addTransferListener(transferListener: TransferListener) {
            partage.ecouteurs.add(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            if (dataSpec.uri != source) {
                // Autre fichier que la vidéo (rare) : directement, comme avant
                val d = amont.createDataSource()
                partage.ecouteurs.forEach { d.addTransferListener(it) }
                direct = d
                return d.open(dataSpec)
            }
            partage.gabarit = dataSpec
            val longueur = if (dataSpec.length == C.LENGTH_UNSET.toLong()) -1L else dataSpec.length
            val lisibles = lecture.ouvrir(dataSpec.position, longueur)
            ouverte = true
            return if (lisibles < 0) C.LENGTH_UNSET.toLong() else lisibles
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            direct?.let { return it.read(buffer, offset, length) }
            val n = lecture.lire(buffer, offset, length)
            return if (n < 0) C.RESULT_END_OF_INPUT else n
        }

        override fun getUri(): Uri? = direct?.uri ?: if (ouverte) (partage.adresse ?: source) else null

        override fun getResponseHeaders(): Map<String, List<String>> = direct?.responseHeaders ?: partage.enTetes

        override fun close() {
            val d = direct
            if (d != null) {
                direct = null
                d.close()
                return
            }
            ouverte = false
            lecture.fermer()
        }
    }
}
