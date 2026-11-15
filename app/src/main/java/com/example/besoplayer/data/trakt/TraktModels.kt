package com.example.besoplayer.data.trakt

import com.google.gson.annotations.SerializedName

data class TraktTokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String,
    @SerializedName("expires_in") val expiresIn: Long,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("scope") val scope: String,
    @SerializedName("created_at") val createdAt: Long
)

data class TraktDeviceCodeResponse(
    @SerializedName("device_code") val deviceCode: String,
    @SerializedName("user_code") val userCode: String,
    @SerializedName("verification_url") val verificationUrl: String,
    @SerializedName("expires_in") val expiresIn: Int,
    @SerializedName("interval") val interval: Int
)

data class TraktMovie(
    val title: String,
    val year: Int? = null,
    val ids: TraktIds
)

data class TraktShow(
    val title: String,
    val year: Int? = null,
    val ids: TraktIds
)

data class TraktEpisode(
    val season: Int,
    val number: Int,
    val title: String? = null,
    val ids: TraktIds
)

data class TraktIds(
    val trakt: Int? = null,
    val slug: String? = null,
    val tvdb: Int? = null,
    val imdb: String? = null,
    val tmdb: Int? = null
)

data class TraktScrobbleRequest(
    val movie: TraktMovie? = null,
    val show: TraktShow? = null,
    val episode: TraktEpisode? = null,
    val progress: Float, // 0-100
    @SerializedName("app_version") val appVersion: String = "1.0",
    @SerializedName("app_date") val appDate: String = "2024-01-01"
)

data class TraktSearchResponse(
    val type: String,
    val score: Float,
    val movie: TraktMovie? = null,
    val show: TraktShow? = null,
    val episode: TraktEpisode? = null
)
