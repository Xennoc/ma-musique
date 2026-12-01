package fr.xennoc.mamusique.data

import android.net.Uri
import java.text.Normalizer

const val UNKNOWN_ARTIST = "Artiste inconnu"
const val UNKNOWN_ALBUM = "Album inconnu"

data class Song(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val track: Int,
    val year: Int,
    /** Dossier relatif, ex. "Music/MaMusique/Daft Punk - Discovery/" */
    val folder: String,
    val fileName: String,
    val mimeType: String,
) {
    /** Identifiant stable (chemin) utilisé par les playlists. */
    val key: String get() = folder + fileName
    val hasAlbum: Boolean get() = album != UNKNOWN_ALBUM
    val hasArtist: Boolean get() = artist != UNKNOWN_ARTIST
    val trackNumber: Int get() = if (track >= 1000) track % 1000 else track
}

data class Album(
    val key: String,
    val name: String,
    val artist: String,
    val songs: List<Song>,
) {
    val cover: Song get() = songs.first()
    val year: Int get() = songs.maxOfOrNull { it.year } ?: 0
}

data class Artist(
    val name: String,
    val songs: List<Song>,
    val albums: List<Album>,
)

data class Playlist(
    val id: Long,
    val name: String,
    val songKeys: List<String>,
)

data class Library(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
) {
    val byId: Map<Long, Song> by lazy { songs.associateBy { it.id } }
    val byKey: Map<String, Song> by lazy { songs.associateBy { it.key } }
}

fun buildLibrary(rawSongs: List<Song>): Library {
    val songs = rawSongs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    val albums = songs
        .groupBy { if (it.hasAlbum) "id:${it.albumId}|${norm(it.album)}" else "none" }
        .map { (key, list) ->
            val sorted = list.sortedWith(compareBy<Song>({ it.track }, { it.title.lowercase() }))
            val artist = list.groupingBy { it.albumArtist }.eachCount().maxByOrNull { it.value }?.key
                ?: UNKNOWN_ARTIST
            Album(key, sorted.first().album, artist, sorted)
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    val artists = songs
        .groupBy { it.artist }
        .map { (name, list) ->
            val ids = list.map { it.id }.toSet()
            Artist(
                name = name,
                songs = list,
                albums = albums.filter { a -> a.songs.any { it.id in ids } },
            )
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    return Library(songs, albums, artists)
}

private val accents = "\\p{Mn}+".toRegex()
private val nonAlnum = "[^a-z0-9]".toRegex()

/** Minuscules, sans accents ni ponctuation : sert à comparer et chercher. */
fun norm(s: String): String =
    Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(accents, "")
        .replace(nonAlnum, "")

fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
