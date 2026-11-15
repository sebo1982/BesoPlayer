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
    val history: List<PlaylistItem>? = null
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
