package be.sebo.besoplayer.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "m3u_accounts")
data class M3UAccount(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,           // Nom du compte (ex: "Compte IPTV 1")
    val url: String,            // URL M3U ou URL du portail
    val username: String? = null, // Optionnel: identifiant Xtream
    val password: String? = null, // Optionnel: mot de passe Xtream
    val macAddress: String? = null, // Optionnel: adresse MAC pour Stalker
    val stalkerSn: String? = null, // Stalker (facultatif): numéro de série de la box (sn)
    val stalkerDeviceId: String? = null, // Stalker (facultatif): device_id
    val stalkerDeviceId2: String? = null, // Stalker (facultatif): device_id2
    val stalkerStbType: String? = null, // Stalker (facultatif): type de box (MAG250, MAG254...)
    val stalkerLink: String? = null, // Stalker (facultatif, 21/12/2026): connexion annoncée, "Ethernet" ou null = WiFi
    val stalkerUserAgent: String? = null, // Stalker (facultatif, 21/12/2026): agent personnalisé, remplace celui du modèle
    val expiryDate: String? = null, // Date d'expiration (Stalker/Xtream)
    val isActive: Boolean = false, // Compte actuellement sélectionné
    val createdAt: Long = System.currentTimeMillis(),
    val hiddenGroupsJson: String? = null, // Liste des noms de groupes cachés en JSON
    val lastIndexedLive: Long = 0,
    val lastIndexedVod: Long = 0,
    val lastIndexedSeries: Long = 0
) {
    /**
     * Détecte le type de compte.
     * Si une URL M3U contient des identifiants (username/password), on le traite comme un compte XTREAM
     * pour bénéficier de l'affichage ordonné par dossiers.
     */
    fun getAccountType(): AccountType {
        if (url.startsWith("enigma2://") || url.contains("enigma2.php")) return AccountType.ENIGMA
        if (macAddress != null) return AccountType.STALKER
        if (username != null && password != null) return AccountType.XTREAM
        
        // Tentative d'extraction depuis l'URL (format standard M3U Xtream)
        val isXtreamUrl = url.contains("username=") && url.contains("password=")
        return if (isXtreamUrl) AccountType.XTREAM else AccountType.M3U
    }
}

enum class AccountType {
    M3U, XTREAM, STALKER, ENIGMA
}
