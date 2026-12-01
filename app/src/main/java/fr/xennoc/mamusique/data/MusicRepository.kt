package fr.xennoc.mamusique.data

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MusicRepository(private val context: Context) {

    private data class Row(val song: Song, val isMusic: Boolean)

    /** Morceaux du dossier choisi (sous-dossiers compris). folder = null : toute la musique du téléphone. */
    fun loadSongs(folder: String?): List<Song> =
        queryAll()
            .filter { row ->
                if (folder == null) row.isMusic
                else row.song.folder.startsWith(folder, ignoreCase = true)
            }
            .map { it.song }

    /** Dossiers contenant de l'audio, avec le nombre de morceaux (dossiers parents inclus). */
    fun folderCounts(): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        for (row in queryAll()) {
            val parts = row.song.folder.trimEnd('/').split('/').filter { it.isNotEmpty() }
            var prefix = ""
            for ((i, part) in parts.withIndex()) {
                if (i >= 4) break
                prefix += "$part/"
                counts[prefix] = (counts[prefix] ?: 0) + 1
            }
        }
        return counts.entries
            .map { it.key to it.value }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first })
    }

    /** Crée le dossier par défaut pour que l'utilisateur le trouve facilement (best effort). */
    fun ensureDefaultFolder() {
        runCatching {
            File(Environment.getExternalStorageDirectory(), Prefs.DEFAULT_FOLDER).mkdirs()
        }
    }

    /** Demande à Android d'indexer les fichiers du dossier (utile juste après une copie). */
    suspend fun rescan(folder: String?) = withContext(Dispatchers.IO) {
        val root = Environment.getExternalStorageDirectory()
        val dir = File(root, folder ?: Environment.DIRECTORY_MUSIC)
        val files = runCatching {
            dir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in AUDIO_EXTENSIONS }
                .map { it.absolutePath }
                .toList()
        }.getOrDefault(emptyList())
        if (files.isEmpty()) return@withContext
        val done = CompletableDeferred<Unit>()
        val remaining = AtomicInteger(files.size)
        MediaScannerConnection.scanFile(context, files.toTypedArray(), null) { _, _ ->
            if (remaining.decrementAndGet() == 0) done.complete(Unit)
        }
        withTimeoutOrNull(60_000) { done.await() }
    }

    private fun queryAll(): List<Row> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.IS_MUSIC,
        )
        if (Build.VERSION.SDK_INT >= 29) projection += "relative_path"
        if (Build.VERSION.SDK_INT >= 30) projection += "album_artist"

        val rows = ArrayList<Row>()
        val cursor = runCatching {
            context.contentResolver.query(collection, projection.toTypedArray(), null, null, null)
        }.getOrNull() ?: return rows

        cursor.use { c ->
            val iId = c.getColumnIndex(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val iDuration = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val iTrack = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
            val iName = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val iMime = c.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val iData = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val iIsMusic = c.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
            val iRel = c.getColumnIndex("relative_path")
            val iAlbumArtist = c.getColumnIndex("album_artist")

            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val data = c.str(iData)
                val fileName = c.str(iName) ?: data?.substringAfterLast('/') ?: "?"
                val folder = c.str(iRel) ?: relativeFromData(data)
                val artist = cleanTag(c.str(iArtist)) ?: UNKNOWN_ARTIST
                val albumArtist = cleanTag(c.str(iAlbumArtist)) ?: artist
                var album = cleanTag(c.str(iAlbum)) ?: UNKNOWN_ALBUM
                // Sans tag d'album, Android met le nom du dossier : on l'ignore pour les dossiers génériques.
                if (norm(album) in GENERIC_FOLDER_NAMES) album = UNKNOWN_ALBUM
                val title = c.str(iTitle)?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast('.')

                val song = Song(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    title = title,
                    artist = artist,
                    albumArtist = albumArtist,
                    album = album,
                    albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else 0L,
                    durationMs = if (iDuration >= 0) c.getLong(iDuration) else 0L,
                    track = if (iTrack >= 0) c.getInt(iTrack) else 0,
                    year = if (iYear >= 0) c.getInt(iYear) else 0,
                    folder = folder,
                    fileName = fileName,
                    mimeType = c.str(iMime) ?: "",
                )
                val isMusic = iIsMusic < 0 || c.getInt(iIsMusic) != 0
                rows += Row(song, isMusic)
            }
        }
        return rows
    }

    private fun Cursor.str(index: Int): String? =
        if (index < 0 || isNull(index)) null else getString(index)

    private fun cleanTag(value: String?): String? =
        value?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }

    private fun relativeFromData(data: String?): String {
        if (data == null) return ""
        val dir = data.substringBeforeLast('/', "")
        val root = Environment.getExternalStorageDirectory().absolutePath
        val rel = when {
            dir.startsWith("$root/") -> dir.removePrefix("$root/")
            dir == root -> ""
            else -> dir.replaceFirst(Regex("^/storage/[^/]+/(\\d+/)?"), "")
        }
        return if (rel.isEmpty()) "" else "$rel/"
    }

    companion object {
        val AUDIO_EXTENSIONS = setOf("flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "alac", "aiff", "aif", "wma")
        private val GENERIC_FOLDER_NAMES = setOf("music", "musique", "mamusique", "download", "downloads", "0")
    }
}
