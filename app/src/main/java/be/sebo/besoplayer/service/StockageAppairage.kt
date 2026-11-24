package be.sebo.besoplayer.service

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import be.sebo.besoplayer.util.RegistreAppairage
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Rangement du registre des appareils appairés (24/11/2026).
 *
 * - Dans noBackupFilesDir : jamais copié par la sauvegarde d'Android ni par adb backup, et absent des sauvegardes de
 *   BesoPlayer (qui ne lisent que la base et les réglages). Importer la sauvegarde d'un téléphone sur un autre ne
 *   copie donc ni son identité ni ses clés.
 * - Chiffré par une clé du coffre matériel d'Android (AndroidKeyStore), qui ne quitte jamais l'appareil.
 *   Si ce coffre fait défaut (certaines box), le fichier reste en clair, mais seulement dans l'espace privé de l'appli.
 * - Écriture atomique (fichier temporaire puis renommage) : une coupure ne laisse jamais un fichier à moitié écrit.
 */
class StockageAppairage(context: Context) : RegistreAppairage.Stockage {

    private val fichier = File(context.noBackupFilesDir, "besolink-appairages")

    override fun lire(): String? {
        if (!fichier.exists()) return null
        val octets = fichier.readBytes()
        if (octets.size < 4) return null
        val entete = String(octets, 0, 4, Charsets.US_ASCII)
        val corps = octets.copyOfRange(4, octets.size)
        return when (entete) {
            ENTETE_CHIFFRE -> try {
                String(dechiffrer(corps), Charsets.UTF_8)
            } catch (e: Exception) {
                Log.w(TAG, "Registre des appareils appairés illisible (clé du coffre perdue ?) : appairages à refaire", e)
                null
            }
            ENTETE_CLAIR -> String(corps, Charsets.UTF_8)
            else -> null
        }
    }

    override fun ecrire(contenu: String) {
        val texte = contenu.toByteArray(Charsets.UTF_8)
        val octets = try {
            ENTETE_CHIFFRE.toByteArray(Charsets.US_ASCII) + chiffrer(texte)
        } catch (e: Exception) {
            Log.w(TAG, "Coffre d'Android indisponible : registre gardé dans l'espace privé de l'appli, sans chiffrement", e)
            ENTETE_CLAIR.toByteArray(Charsets.US_ASCII) + texte
        }
        val temporaire = File(fichier.parentFile, fichier.name + ".tmp")
        temporaire.writeBytes(octets)
        if (!temporaire.renameTo(fichier)) {
            fichier.delete()
            if (!temporaire.renameTo(fichier)) throw java.io.IOException("Registre des appareils appairés non écrit")
        }
    }

    private fun cle(): SecretKey {
        val coffre = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (coffre.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generateur = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generateur.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generateur.generateKey()
    }

    /** Vecteur de 12 octets (tiré par le coffre) suivi du texte chiffré. */
    private fun chiffrer(texte: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, cle())
        val iv = c.iv
        require(iv.size == 12) { "Vecteur inattendu" }
        return iv + c.doFinal(texte)
    }

    private fun dechiffrer(corps: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, cle(), GCMParameterSpec(128, corps, 0, 12))
        return c.doFinal(corps, 12, corps.size - 12)
    }

    companion object {
        private const val TAG = "BesoLink"
        private const val ALIAS = "besolink-registre"
        private const val ENTETE_CHIFFRE = "BLK1"
        private const val ENTETE_CLAIR = "BLC1"

        @Volatile
        private var registre: RegistreAppairage? = null

        /** Le registre unique de l'appli (le même pour l'écran, le widget et les tâches d'arrière-plan). */
        fun registre(context: Context): RegistreAppairage =
            registre ?: synchronized(this) {
                registre ?: RegistreAppairage(StockageAppairage(context.applicationContext)).also { registre = it }
            }

        /** Nom montré à l'autre appareil : celui choisi dans les réglages d'Android, sinon le modèle. */
        fun nomAppareil(context: Context): String {
            val choisi = try {
                android.provider.Settings.Global.getString(context.contentResolver, "device_name")
            } catch (e: Exception) {
                null
            }
            return (choisi?.trim()?.ifBlank { null } ?: android.os.Build.MODEL ?: "Appareil").take(60)
        }
    }
}
