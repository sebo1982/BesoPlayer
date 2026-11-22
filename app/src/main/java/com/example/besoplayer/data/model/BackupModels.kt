package com.example.besoplayer.data.model

data class BackupData(
    val version: Int = 1,
    val accounts: List<M3UAccount>? = null,
    val epgSources: List<EpgSource>? = null,
    val favorites: List<PlaylistItem>? = null,
    val dnsSettings: DnsBackup? = null,
    val traktAuth: TraktBackup? = null,
    val tmdbSettings: TmdbBackup? = null,
    val radios: List<RadioItem>? = null,
    val playbackProgress: List<PlaybackProgress>? = null,
    val history: List<PlaylistItem>? = null,
    // Ajoutés le 22/11/2026 pour passer d'une appli à l'autre sans rien perdre (nouveau nom interne) :
    // la progression est rangée par profil, sans les profils elle devenait invisible.
    // Une ancienne version de BesoPlayer ignore ces champs ; une sauvegarde ancienne les laisse vides.
    val profiles: List<UserProfile>? = null,
    val reglages: ReglagesBackup? = null
)

/**
 * Réglages qui suivent la personne d'un appareil à l'autre. Les réglages propres à l'appareil
 * (mode télé, position du menu, format d'image, lecteur externe, dernière télé) n'y sont pas.
 * À l'import, un réglage ne s'applique que s'il n'a jamais été choisi sur l'appareil.
 */
data class ReglagesBackup(
    val seriesIntroDurations: String? = null,
    val autoSkipIntros: Boolean? = null,
    val autoPlayNext: Boolean? = null,
    val consecutiveEpisodesCount: Int? = null,
    val defaultAudioLang: String? = null,
    val defaultVideoLang: String? = null,
    val askProfileOnStartup: Boolean? = null
)

data class DnsBackup(
    val selectedProvider: String,
    val customProviders: Set<String>,
    val hiddenProviders: Set<String>
)

data class TraktBackup(
    val accessToken: String?,
    val refreshToken: String?,
    val clientId: String? = null,
    val clientSecret: String? = null
)

data class TmdbBackup(
    val apiKey: String?
)
