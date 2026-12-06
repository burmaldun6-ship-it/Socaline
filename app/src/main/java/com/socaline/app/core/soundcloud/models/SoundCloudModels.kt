package com.socaline.app.core.soundcloud.models

import androidx.annotation.StringRes
import com.socaline.app.R

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val artistAvatarUrl: String?,
    val durationMs: Long,
    val artworkUrl: String?,
    val waveformUrl: String?,
    val permalinkUrl: String?,
    val playbackCount: Long = 0,
    val likesCount: Long = 0,
    val transcodings: List<Transcoding> = emptyList()
)

data class Transcoding(
    val url: String,
    val preset: String,
    val duration: Long,
    val formatProtocol: String, // "progressive" or "hls"
    val mimeType: String        // "audio/mpeg" or "audio/ogg; codecs=\"opus\""
)

data class Artist(
    val id: Long,
    val username: String,
    val avatarUrl: String?,
    val description: String?,
    val followersCount: Long = 0,
    val trackCount: Int = 0,
    val topTracks: List<Track> = emptyList(),
    /** Новый трек/сингл — если он свежее последнего альбома. */
    val latestRelease: Track? = null,
    /** Новый альбом — если он свежее последнего трека; открывается через экран плейлиста. */
    val latestAlbumId: Long? = null,
    val latestAlbumTitle: String? = null,
    val latestAlbumArtworkUrl: String? = null
)

data class Playlist(
    val id: Long,
    val title: String,
    val user: String,
    val artworkUrl: String?,
    val trackCount: Int,
    val tracks: List<Track> = emptyList()
)

data class DiscoveryItem(
    val playlistId: Long?,
    val urn: String?,
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val trackCount: Int
)

data class DiscoverySection(
    val title: String,
    val items: List<DiscoveryItem>
)

enum class SearchTab(@StringRes val titleRes: Int) {
    ALL(R.string.tab_all),
    TRACKS(R.string.tab_tracks),
    PEOPLE(R.string.tab_people),
    PLAYLISTS(R.string.tab_playlists),
    ALBUMS(R.string.tab_albums)
}

enum class AudioQuality(@StringRes val titleRes: Int, @StringRes val descriptionRes: Int) {
    AUTO(R.string.quality_auto_title, R.string.quality_auto_desc),
    HIGH_MP3(R.string.quality_high_title, R.string.quality_high_desc),
    DATA_SAVER(R.string.quality_saver_title, R.string.quality_saver_desc)
}
