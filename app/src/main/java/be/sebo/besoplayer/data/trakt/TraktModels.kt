package be.sebo.besoplayer.data.trakt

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

// Sans numéros d'épisode, Trakt veut la série et un épisode fait de sa saison et de son numéro seulement
// (doc officielle, Scrobble). Avant le 02/12/2026, un épisode reconnu par le titre partait avec les numéros
// de la SÉRIE dans ses « ids » : Trakt le cherchait par ces numéros-là.
data class TraktEpisode(
    val season: Int,
    val number: Int,
    val title: String? = null,
    val ids: TraktIds? = null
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

// --- Historique (02/12/2026) : un « vu » marqué à la main part dans l'historique Trakt du compte relié ---------
// Doc officielle, Sync > Add to History (POST sync/history) : films, ou une série avec ses saisons et leurs
// épisodes ; « watched_at » en UTC. Gson n'écrit pas les champs nuls. Noms gardés par proguard-rules.pro.

data class TraktHistoriqueDemande(
    val movies: List<TraktHistoriqueFilm>? = null,
    val shows: List<TraktHistoriqueSerie>? = null
)

data class TraktHistoriqueFilm(
    val ids: TraktIds,
    @SerializedName("watched_at") val watchedAt: String
)

data class TraktHistoriqueSerie(
    val ids: TraktIds,
    val seasons: List<TraktHistoriqueSaison>
)

data class TraktHistoriqueSaison(
    val number: Int,
    val episodes: List<TraktHistoriqueEpisode>
)

data class TraktHistoriqueEpisode(
    val number: Int,
    @SerializedName("watched_at") val watchedAt: String
)

/** Réponse de l'ajout : ce qui a été ajouté et ce que Trakt n'a pas reconnu. */
data class TraktHistoriqueReponse(
    val added: TraktHistoriqueCompte? = null,
    @SerializedName("not_found") val notFound: TraktHistoriqueNonTrouves? = null
)

data class TraktHistoriqueCompte(
    val movies: Int? = null,
    val episodes: Int? = null
)

data class TraktHistoriqueNonTrouves(
    val movies: List<com.google.gson.JsonElement>? = null,
    val shows: List<com.google.gson.JsonElement>? = null,
    val seasons: List<com.google.gson.JsonElement>? = null,
    val episodes: List<com.google.gson.JsonElement>? = null
)

/** Une ligne de l'historique d'un film (GET sync/history/movies/{id}) : seule sa présence compte. */
data class TraktHistoriqueLigne(
    val id: Long? = null,
    val action: String? = null
)

/** Avancement d'une série (GET shows/{id}/progress/watched) : les épisodes déjà vus, saison par saison. */
data class TraktAvancementSerie(
    val seasons: List<TraktAvancementSaison>? = null
)

data class TraktAvancementSaison(
    val number: Int,
    val episodes: List<TraktAvancementEpisode>? = null
)

data class TraktAvancementEpisode(
    val number: Int,
    val completed: Boolean = false
)

/**
 * Un « vu » à envoyer à Trakt, gardé dans la file d'attente (TraktAuthManager, en Gson) tant qu'il n'est pas parti :
 * un film, ou des épisodes d'une même série. [vuLe] = date UTC du marquage, envoyée telle quelle même plus tard.
 */
data class TraktVuEnAttente(
    val type: String,
    val titre: String,
    val annee: Int? = null,
    val tmdb: Int? = null,
    val imdb: String? = null,
    val episodes: List<TraktVuEpisode>? = null,
    val vuLe: String,
    val creeLe: Long,
    val essais: Int = 0
)

data class TraktVuEpisode(
    val saison: Int,
    val numero: Int
)
