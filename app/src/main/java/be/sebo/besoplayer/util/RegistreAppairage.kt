package be.sebo.besoplayer.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Un appareil avec lequel cet appareil est appairé (24/11/2026), et la clé propre à ce couple.
 *
 * [ilMePilote] : il m'envoie des ordres (je suis la télé, il est le téléphone).
 * [jeLePilote] : je lui envoie des ordres, il me renvoie l'état de sa lecture.
 * Un même couple peut avoir les deux, s'il s'est appairé dans les deux sens (deux téléphones qui s'échangent
 * leurs sauvegardes) : la clé est alors celle du dernier appairage, la même des deux côtés.
 */
data class Appairage(
    val id: String,
    val nom: String,
    /** Clé AES de 32 octets, en hexadécimal. */
    val cle: String,
    val ilMePilote: Boolean,
    val jeLePilote: Boolean,
    val depuis: Long,
    val vuA: Long = 0L
) {
    fun cleOctets(): ByteArray = Hexa.octets(cle)

    /** Jamais la clé dans un journal. */
    override fun toString() = "Appairage(id=$id, nom=$nom, ilMePilote=$ilMePilote, jeLePilote=$jeLePilote)"
}

/** Ce dont la conversation sécurisée a besoin du registre (remplaçable dans les tests). */
interface Appairages {
    fun idLocal(): String
    fun trouver(id: String): Appairage?
    fun enregistrer(id: String, nom: String, cle: ByteArray, ilMePilote: Boolean, maintenant: Long)
    fun noterVu(id: String, maintenant: Long)
}

/**
 * Registre des appareils appairés, avec l'identifiant de cet appareil.
 *
 * Rangé hors des sauvegardes de BesoPlayer et d'Android (voir service/StockageAppairage.kt) : importer la sauvegarde
 * d'un téléphone sur un autre ne copie ni son identité ni ses clés. Format texte simple, à l'abri du brouillage R8
 * de la version finale (un format par réflexion changerait de noms d'une version à l'autre et perdrait les appairages) :
 *   BLREG1 <id de cet appareil>
 *   A <id> <clé hex> <il me pilote 0|1> <je le pilote 0|1> <depuis> <vu à> <nom en base64>
 * Logique pure, testable sans Android.
 */
class RegistreAppairage(private val stockage: Stockage) : Appairages {

    /** Lecture et écriture du contenu (fichier chiffré sur l'appareil, mémoire dans les tests). */
    interface Stockage {
        fun lire(): String?
        fun ecrire(contenu: String)
    }

    private var id: String
    private val appareils = LinkedHashMap<String, Appairage>()
    private val _liste = MutableStateFlow<List<Appairage>>(emptyList())

    /** Les appareils appairés, pour l'écran des réglages (du plus récent au plus ancien). */
    val liste: StateFlow<List<Appairage>> = _liste.asStateFlow()

    init {
        val lu = try { stockage.lire() } catch (e: Exception) { null }
        val lignes = lu?.lines().orEmpty()
        val entete = lignes.firstOrNull()?.split(' ')
        if (entete != null && entete.size == 2 && entete[0] == ENTETE && ProtocoleBesoLink.idValide(entete[1])) {
            id = entete[1]
            lignes.drop(1).mapNotNull(::lireLigne).forEach { appareils[it.id] = it }
        } else {
            // Premier démarrage, ou contenu illisible : nouvelle identité, aucun appairage (il suffit de réappairer)
            id = ProtocoleBesoLink.nouvelId()
            sauver()
        }
        publier()
    }

    @Synchronized
    override fun idLocal(): String = id

    @Synchronized
    override fun trouver(id: String): Appairage? = appareils[id]

    @Synchronized
    override fun enregistrer(id: String, nom: String, cle: ByteArray, ilMePilote: Boolean, maintenant: Long) {
        val avant = appareils[id]
        appareils[id] = Appairage(
            id = id,
            nom = nom.replace('\n', ' ').trim().ifBlank { "Appareil" },
            cle = Hexa.texte(cle),
            ilMePilote = ilMePilote || (avant?.ilMePilote ?: false),
            jeLePilote = !ilMePilote || (avant?.jeLePilote ?: false),
            depuis = maintenant,
            vuA = maintenant
        )
        sauver()
        publier()
    }

    @Synchronized
    override fun noterVu(id: String, maintenant: Long) {
        val a = appareils[id] ?: return
        val aSauver = maintenant - a.vuA > VU_A_SAUVER_MS
        appareils[id] = a.copy(vuA = maintenant)
        // Pas une écriture à chaque touche de la télécommande : une fois toutes les 6 heures suffit
        if (aSauver) { sauver(); publier() }
    }

    /** Oublie un appareil : il devra s'appairer de nouveau. */
    @Synchronized
    fun oublier(id: String) {
        if (appareils.remove(id) != null) {
            sauver()
            publier()
        }
    }

    private fun publier() {
        _liste.value = appareils.values.sortedByDescending { it.depuis }
    }

    private fun sauver() {
        val texte = buildString {
            append(ENTETE).append(' ').append(id).append('\n')
            appareils.values.forEach { a ->
                append("A ").append(a.id).append(' ').append(a.cle).append(' ')
                    .append(if (a.ilMePilote) '1' else '0').append(' ')
                    .append(if (a.jeLePilote) '1' else '0').append(' ')
                    .append(a.depuis).append(' ').append(a.vuA).append(' ')
                    .append(ProtocoleBesoLink.versLigne(a.nom)).append('\n')
            }
        }
        try { stockage.ecrire(texte) } catch (e: Exception) { /* gardé en mémoire : réessayé au prochain changement */ }
    }

    private fun lireLigne(ligne: String): Appairage? {
        val p = ligne.trim().split(' ')
        if (p.size != 8 || p[0] != "A" || !ProtocoleBesoLink.idValide(p[1])) return null
        if (p[2].length != 64 || Hexa.octetsOuNull(p[2]) == null) return null
        return Appairage(
            id = p[1],
            nom = ProtocoleBesoLink.deLigne(p[7])?.ifBlank { null } ?: "Appareil",
            cle = p[2],
            ilMePilote = p[3] == "1",
            jeLePilote = p[4] == "1",
            depuis = p[5].toLongOrNull() ?: 0L,
            vuA = p[6].toLongOrNull() ?: 0L
        )
    }

    companion object {
        const val ENTETE = "BLREG1"
        private const val VU_A_SAUVER_MS = 6 * 60 * 60 * 1000L
    }
}

/** Hexadécimal en minuscules. */
object Hexa {
    private const val CHIFFRES = "0123456789abcdef"

    fun texte(octets: ByteArray): String {
        val sb = StringBuilder(octets.size * 2)
        octets.forEach { b ->
            val v = b.toInt() and 0xFF
            sb.append(CHIFFRES[v ushr 4]).append(CHIFFRES[v and 0x0F])
        }
        return sb.toString()
    }

    fun octets(texte: String): ByteArray = octetsOuNull(texte) ?: throw IllegalArgumentException("Hexadécimal invalide")

    fun octetsOuNull(texte: String): ByteArray? {
        if (texte.length % 2 != 0) return null
        val t = texte.lowercase()
        val sortie = ByteArray(t.length / 2)
        for (i in sortie.indices) {
            val fort = CHIFFRES.indexOf(t[2 * i])
            val faible = CHIFFRES.indexOf(t[2 * i + 1])
            if (fort < 0 || faible < 0) return null
            sortie[i] = ((fort shl 4) or faible).toByte()
        }
        return sortie
    }
}
