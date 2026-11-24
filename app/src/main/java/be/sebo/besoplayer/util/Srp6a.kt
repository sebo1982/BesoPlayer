package be.sebo.besoplayer.util

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Échange de clé protégé par un code court : SRP-6a (RFC 5054 et RFC 2945), le principe qu'Apple utilise pour HomeKit.
 *
 * Pourquoi (24/11/2026) : l'appareil qui reçoit (la télé) affiche un code à 6 chiffres que l'on tape sur l'autre
 * (le téléphone). Le code ne passe jamais sur le réseau. Quelqu'un qui écoute l'échange, ou qui se fait passer pour
 * l'un des deux appareils, ne peut pas le retrouver après coup en essayant tous les codes : il n'a droit qu'à un
 * essai par appairage, et la télé annule le code au premier échec. À la fin, les deux appareils partagent une clé
 * de 32 octets que personne d'autre ne connaît.
 *
 * Groupe : 3072 bits de la RFC 5054 (annexe A, recopié de rfc-editor.org le 24/11/2026), générateur 5.
 * Empreinte : SHA-256. Exposants secrets de 256 bits. Logique pure, testable sans Android.
 */
object Srp6a {

    private const val N_HEX =
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DDEF9519B3CD3A431B302B0A6DF25F1437" +
        "4FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7EDEE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF05" +
        "98DA48361C55D39A69163FA8FD24CF5F83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B" +
        "E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA051015728E5A8AAAC42DAD33170D04507A33" +
        "A85521ABDF1CBA64ECFB850458DBEF0A8AEA71575D060C7DB3970F85A6E1E4C7ABF5AE8CDB0933D71E8C94E04A25619DCEE3D2261AD2EE6BF12FFA06D98A0864" +
        "D87602733EC86A64521F2B18177B200CBBE117577A615D6C770988C0BAD946E208E24FA074E5AB3143DB5BFCE0FD108E4B82D120A93AD2CAFFFFFFFFFFFFFFFF"

    /** Le grand nombre premier du groupe. */
    val N: BigInteger = BigInteger(N_HEX, 16)

    /** Le générateur du groupe. */
    val G: BigInteger = BigInteger.valueOf(5)

    /** Taille de N en octets (384) : tous les nombres échangés sont complétés à cette taille avant l'empreinte. */
    private val TAILLE = (N.bitLength() + 7) / 8

    private val hasard = SecureRandom()

    /** Nombre écrit sur [TAILLE] octets, zéros en tête (PAD de la RFC 5054). */
    internal fun pad(x: BigInteger): ByteArray {
        val brut = x.toByteArray()
        // toByteArray ajoute un octet nul de signe quand le premier bit est à 1 : on le retire
        val sansSigne = if (brut.size > 1 && brut[0] == 0.toByte()) brut.copyOfRange(1, brut.size) else brut
        require(sansSigne.size <= TAILLE) { "Nombre plus grand que le groupe" }
        return ByteArray(TAILLE - sansSigne.size) + sansSigne
    }

    /** Empreinte SHA-256 des morceaux mis bout à bout. */
    fun h(vararg morceaux: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        morceaux.forEach { md.update(it) }
        return md.digest()
    }

    private fun hn(vararg morceaux: ByteArray) = BigInteger(1, h(*morceaux))

    /** Multiplicateur k = H(N | PAD(g)) de SRP-6a. */
    private val K_MULT: BigInteger = hn(pad(N), pad(G))

    private fun x(sel: ByteArray, identite: String, code: String): BigInteger =
        hn(sel, h("$identite:$code".toByteArray(Charsets.UTF_8)))

    private fun aleatoire(octets: Int) = ByteArray(octets).also { hasard.nextBytes(it) }

    private fun exposant(): BigInteger = BigInteger(1, aleatoire(32))

    /** Nombre reçu de l'autre appareil acceptable : entre 1 et N - 1 (A ou B multiple de N = attaque connue). */
    private fun valide(x: BigInteger) = x.signum() > 0 && x < N

    /** M1 = H(H(N) xor H(g) | H(I) | sel | A | B | K) (RFC 2945). */
    private fun preuveClient(identite: String, sel: ByteArray, a: BigInteger, b: BigInteger, k: ByteArray): ByteArray {
        val hN = h(pad(N))
        val hG = h(pad(G))
        val melange = ByteArray(hN.size) { (hN[it].toInt() xor hG[it].toInt()).toByte() }
        return h(melange, h(identite.toByteArray(Charsets.UTF_8)), sel, pad(a), pad(b), k)
    }

    /** M2 = H(A | M1 | K). */
    private fun preuveServeur(a: BigInteger, m1: ByteArray, k: ByteArray) = h(pad(a), m1, k)

    /**
     * Côté appareil qui affiche le code (la télé). [identite] lie l'échange aux deux appareils (« idClient|idServeur ») :
     * un essai fait pour un autre couple d'appareils ne passe pas.
     */
    class Serveur(
        private val identite: String,
        code: String,
        val sel: ByteArray = aleatoire(16),
        private val b: BigInteger = exposant()
    ) {
        private val v: BigInteger = G.modPow(x(sel, identite, code), N)

        /** B = k·v + g^b mod N, envoyé au client avec le sel. */
        val publicB: BigInteger = K_MULT.multiply(v).add(G.modPow(b, N)).mod(N)

        private var m1Attendu: ByteArray? = null
        private var m2: ByteArray? = null
        private var cleSession: ByteArray? = null
        private var verifie = false

        /** Reçoit A du client. Faux si A est invalide : l'échange s'arrête. */
        fun recevoirA(publicA: BigInteger): Boolean {
            if (!valide(publicA)) return false
            val u = hn(pad(publicA), pad(publicB))
            if (u.signum() == 0) return false
            val s = publicA.multiply(v.modPow(u, N)).mod(N).modPow(b, N)
            val k = h(pad(s))
            val m1 = preuveClient(identite, sel, publicA, publicB, k)
            m1Attendu = m1
            m2 = preuveServeur(publicA, m1, k)
            cleSession = k
            return true
        }

        /** Vérifie la preuve du client (donc le code tapé). Bonne : renvoie la preuve du serveur. Mauvaise : null. */
        fun verifierClient(m1: ByteArray): ByteArray? {
            val attendu = m1Attendu ?: return null
            if (!MessageDigest.isEqual(attendu, m1)) return null
            verifie = true
            return m2
        }

        /** Clé partagée (32 octets), seulement après une preuve du client vérifiée. */
        fun cle(): ByteArray? = if (verifie) cleSession else null
    }

    /** Côté appareil où l'on tape le code (le téléphone). */
    class Client(
        private val identite: String,
        private val a: BigInteger = exposant()
    ) {
        /** A = g^a mod N, envoyé en premier. */
        val publicA: BigInteger = G.modPow(a, N)

        private var m2Attendu: ByteArray? = null
        private var cleSession: ByteArray? = null
        private var verifie = false

        /** Preuve du client (M1) à partir du code tapé et de la réponse du serveur. Null si B est invalide. */
        fun preuve(code: String, sel: ByteArray, publicB: BigInteger): ByteArray? {
            if (!valide(publicB)) return null
            val u = hn(pad(publicA), pad(publicB))
            if (u.signum() == 0) return null
            val xx = x(sel, identite, code)
            val base = publicB.subtract(K_MULT.multiply(G.modPow(xx, N))).mod(N)
            val s = base.modPow(a.add(u.multiply(xx)), N)
            val k = h(pad(s))
            val m1 = preuveClient(identite, sel, publicA, publicB, k)
            m2Attendu = preuveServeur(publicA, m1, k)
            cleSession = k
            return m1
        }

        /** Vérifie la preuve du serveur : il connaissait bien le code (ce n'est pas un imposteur). */
        fun verifierServeur(m2: ByteArray): Boolean {
            val attendu = m2Attendu ?: return false
            verifie = MessageDigest.isEqual(attendu, m2)
            return verifie
        }

        /** Clé partagée (32 octets), seulement après une preuve du serveur vérifiée. */
        fun cle(): ByteArray? = if (verifie) cleSession else null
    }
}
