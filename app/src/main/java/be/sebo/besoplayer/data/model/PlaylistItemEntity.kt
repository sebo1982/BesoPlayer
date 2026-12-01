package be.sebo.besoplayer.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

// Repère sur le numéro TheMovieDB (29/11/2026, base version 16, MIGRATION_15_16 de di/DatabaseModule) : la recherche
// cherche les numéros des œuvres trouvées par TheMovieDB dans tous les comptes ; sans repère, chaque recherche
// parcourrait tout l'index.
@Entity(tableName = "playlist_items", indices = [Index(value = ["tmdbId"])])
data class PlaylistItemEntity(
    @PrimaryKey
    val id: String,
    val accountId: Long? = null,
    val categoryType: String = "ALL", // "live", "vod", "series", "m3u", "radio", "ALL"
    val title: String,
    val groupName: String? = null,
    val url: String,
    val logo: String? = null,
    val tvgId: String? = null,
    val isLocked: Boolean = false,
    val isRadio: Boolean = false,
    val isLive: Boolean = false,
    val isMovie: Boolean = false,
    val isSeries: Boolean = false,
    val isFolder: Boolean = false,
    val type: String? = null,
    val epgId: String? = null,
    val tmdbId: String? = null,
    val imdbId: String? = null,
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val plot: String? = null,
    val rating: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val releaseDate: String? = null,
    val categoryId: String? = null,
    val catchup: String? = null,
    val catchupDays: Int? = null,
    val catchupSource: String? = null,
    val seasonNumber: String? = null
) {
    fun toPlaylistItem(): PlaylistItem {
        return PlaylistItem(
            title = title,
            url = url,
            logo = logo,
            group = groupName,
            id = id,
            tvgId = tvgId,
            isLocked = isLocked,
            isRadio = isRadio,
            isLive = isLive,
            isMovie = isMovie,
            isSeries = isSeries,
            isFolder = isFolder,
            type = type,
            epgId = epgId,
            tmdbId = tmdbId,
            imdbId = imdbId,
            seriesId = seriesId,
            seriesTitle = seriesTitle,
            plot = plot,
            rating = rating,
            cast = cast,
            director = director,
            releaseDate = releaseDate,
            categoryId = categoryId,
            accountId = accountId,
            catchup = catchup,
            catchupDays = catchupDays,
            catchupSource = catchupSource,
            seasonNumber = seasonNumber
        )
    }

    companion object {
        fun fromPlaylistItem(item: PlaylistItem, categoryType: String = "ALL"): PlaylistItemEntity {
            return PlaylistItemEntity(
                id = item.id,
                accountId = item.accountId,
                categoryType = categoryType,
                title = item.title,
                groupName = item.group,
                url = item.url,
                logo = item.logo,
                tvgId = item.tvgId,
                isLocked = item.isLocked,
                isRadio = item.isRadio,
                isLive = item.isLive,
                isMovie = item.isMovie,
                isSeries = item.isSeries,
                isFolder = item.isFolder,
                type = item.type,
                epgId = item.epgId,
                tmdbId = item.tmdbId,
                imdbId = item.imdbId,
                seriesId = item.seriesId,
                seriesTitle = item.seriesTitle,
                plot = item.plot,
                rating = item.rating,
                cast = item.cast,
                director = item.director,
                releaseDate = item.releaseDate,
                categoryId = item.categoryId,
                catchup = item.catchup,
                catchupDays = item.catchupDays,
                catchupSource = item.catchupSource,
                seasonNumber = item.seasonNumber
            )
        }
    }
}

@Entity(tableName = "playlist_items_fts")
@Fts4
data class PlaylistItemFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowid: Int = 0,
    val itemId: String,
    val title: String,
    val groupName: String? = null
)
