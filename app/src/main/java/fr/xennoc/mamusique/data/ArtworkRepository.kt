package fr.xennoc.mamusique.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Pochettes : 1) image intégrée au fichier, 2) MusicBrainz + Cover Art Archive,
 * 3) iTunes Search en secours. Les images trouvées sont gardées dans le stockage de l'appli.
 */
class ArtworkRepository(context: Context, private val prefs: Prefs) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "artwork").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = ConcurrentHashMap<String, Deferred<File?>>()
    private val noEmbedded: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val nameCache = ConcurrentHashMap<String, String>()
    private val localPermits = Semaphore(3)
    private val netLock = Mutex()
    @Volatile private var lastMusicBrainzCall = 0L

    private val memory = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val _version = MutableStateFlow(0)
    /** Incrémenté à chaque nouvelle pochette, pour rafraîchir l'affichage. */
    val version: StateFlow<Int> = _version.asStateFlow()

    fun cachedFile(song: Song): File? = File(dir, baseName(song) + ".jpg").takeIf { it.exists() }

    fun memoryBitmap(song: Song, size: Int): Bitmap? = memory.get(baseName(song) + "@" + size)

    suspend fun loadBitmap(song: Song, size: Int): Bitmap? {
        val memKey = baseName(song) + "@" + size
        memory.get(memKey)?.let { return it }
        val file = get(song, prefs.onlineArtwork) ?: return null
        val bmp = withContext(Dispatchers.IO) { decodeSampled(file, size) } ?: return null
        memory.put(memKey, bmp)
        return bmp
    }

    suspend fun get(song: Song, allowNetwork: Boolean): File? {
        cachedFile(song)?.let { return it }
        val name = baseName(song)
        val job = inFlight.computeIfAbsent(name) {
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    fetch(song, name, allowNetwork)
                } finally {
                    inFlight.remove(name)
                }
            }
        }
        return job.await()
    }

    fun clearMissingMarkers() {
        dir.listFiles { f -> f.name.endsWith(".none") }?.forEach { it.delete() }
        noEmbedded.clear()
        inFlight.clear()
        _version.update { it + 1 }
    }

    // ---------------------------------------------------------------------------------------

    private fun baseName(song: Song): String {
        val key = keyFor(song)
        return nameCache.getOrPut(key) { sha1(key) }
    }

    private suspend fun fetch(song: Song, name: String, allowNetwork: Boolean): File? {
        val target = File(dir, "$name.jpg")
        if (target.exists()) return target

        if (name !in noEmbedded) {
            val bytes = localPermits.withPermit { embeddedPicture(song) }
            val saved = bytes?.let { save(it, target) }
            if (saved != null) return saved
            noEmbedded.add(name)
        }

        if (!allowNetwork) return null
        val marker = File(dir, "$name.none")
        if (marker.exists()) return null

        return netLock.withLock {
            if (target.exists()) {
                target
            } else {
                val bytes = runCatching { fetchOnline(song) }.getOrNull()
                val saved = bytes?.let { save(it, target) }
                if (saved == null) runCatching { marker.createNewFile() }
                saved
            }
        }
    }

    private fun embeddedPicture(song: Song): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, song.uri)
            retriever.embeddedPicture
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Valide l'image, la réduit à 1000 px max et l'enregistre en JPEG. */
    private fun save(bytes: ByteArray, target: File): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1000 && bounds.outHeight / (sample * 2) >= 1000) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        return try {
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            val tmp = File(target.path + ".tmp")
            tmp.writeBytes(out.toByteArray())
            if (!tmp.renameTo(target)) return null
            _version.update { it + 1 }
            target
        } catch (e: Exception) {
            null
        } finally {
            bmp.recycle()
        }
    }

    private fun decodeSampled(file: File, reqSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqSize && bounds.outHeight / (sample * 2) >= reqSize) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    // ------------------------------- Recherche en ligne ------------------------------------

    private fun fetchOnline(song: Song): ByteArray? {
        if (!song.hasArtist && song.albumArtist == UNKNOWN_ARTIST) return null
        return fromMusicBrainz(song) ?: fromItunes(song)
    }

    private fun fromMusicBrainz(song: Song): ByteArray? {
        val artist = mainArtist(if (song.hasAlbum) song.albumArtist else song.artist)
        if (song.hasAlbum) {
            val album = cleanTitle(song.album)
            val query = "releasegroup:\"${lucene(album)}\" AND artist:\"${lucene(artist)}\""
            val json = musicBrainz("release-group", query) ?: return null
            val groups = json.optJSONArray("release-groups") ?: return null
            for (i in 0 until minOf(groups.length(), 3)) {
                val g = groups.getJSONObject(i)
                if (g.optInt("score", 0) < 85) continue
                val bytes = httpGet("https://coverartarchive.org/release-group/${g.getString("id")}/front-500")
                if (bytes != null) return bytes
            }
        } else {
            val title = cleanTitle(song.title)
            val query = "recording:\"${lucene(title)}\" AND artist:\"${lucene(artist)}\""
            val json = musicBrainz("recording", query) ?: return null
            val recordings = json.optJSONArray("recordings") ?: return null
            var tries = 0
            for (i in 0 until recordings.length()) {
                val r = recordings.getJSONObject(i)
                if (r.optInt("score", 0) < 85) continue
                val releases = r.optJSONArray("releases") ?: continue
                for (j in 0 until releases.length()) {
                    val groupId = releases.getJSONObject(j).optJSONObject("release-group")?.optString("id")
                    if (groupId.isNullOrEmpty()) continue
                    val bytes = httpGet("https://coverartarchive.org/release-group/$groupId/front-500")
                    if (bytes != null) return bytes
                    if (++tries >= 3) return null
                }
            }
        }
        return null
    }

    private fun musicBrainz(entity: String, query: String): JSONObject? {
        // MusicBrainz demande au maximum 1 requête par seconde.
        val wait = lastMusicBrainzCall + 1100 - System.currentTimeMillis()
        if (wait > 0) Thread.sleep(wait)
        lastMusicBrainzCall = System.currentTimeMillis()
        val url = "https://musicbrainz.org/ws/2/$entity/?fmt=json&limit=5&query=" + enc(query)
        val bytes = httpGet(url) ?: return null
        return runCatching { JSONObject(String(bytes)) }.getOrNull()
    }

    private fun fromItunes(song: Song): ByteArray? {
        val artist = mainArtist(if (song.hasAlbum) song.albumArtist else song.artist)
        val name = cleanTitle(if (song.hasAlbum) song.album else song.title)
        val entity = if (song.hasAlbum) "album" else "song"
        val url = "https://itunes.apple.com/search?media=music&entity=$entity&limit=10&term=" + enc("$artist $name")
        val bytes = httpGet(url) ?: return null
        val results = runCatching { JSONObject(String(bytes)).optJSONArray("results") }.getOrNull() ?: return null
        var fallback: String? = null
        for (i in 0 until results.length()) {
            val r = results.getJSONObject(i)
            val art = r.optString("artworkUrl100").takeIf { it.isNotEmpty() } ?: continue
            if (!similar(r.optString("artistName"), artist)) continue
            val other = if (song.hasAlbum) r.optString("collectionName") else r.optString("trackName")
            if (similar(cleanTitle(other), name)) {
                fallback = art
                break
            }
            if (fallback == null && !song.hasAlbum) fallback = art
        }
        val art = fallback ?: return null
        return httpGet(art.replace("100x100bb", "600x600bb")) ?: httpGet(art)
    }

    private fun httpGet(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json, image/*")
            if (conn.responseCode !in 200..299) null else conn.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val USER_AGENT = "MaMusique/1.0 ( https://github.com/Xennoc/ma-musique )"

        fun keyFor(song: Song): String =
            if (song.hasAlbum) "a|" + norm(song.albumArtist) + "|" + norm(song.album)
            else "t|" + norm(song.artist) + "|" + norm(song.title)

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        private fun lucene(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

        private val bracketed = Regex("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]")
        private fun cleanTitle(s: String): String = s.replace(bracketed, "").trim().ifEmpty { s }

        private val featuring = Regex("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s+.*$")
        private fun mainArtist(s: String): String = s.replace(featuring, "").trim().ifEmpty { s }

        private fun similar(a: String, b: String): Boolean {
            val na = norm(a)
            val nb = norm(b)
            return na.isNotEmpty() && nb.isNotEmpty() && (na.contains(nb) || nb.contains(na))
        }
    }
}
