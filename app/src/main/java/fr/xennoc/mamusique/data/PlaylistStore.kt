package fr.xennoc.mamusique.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Playlists et favoris, enregistrés dans un petit fichier JSON privé à l'appli. */
class PlaylistStore(context: Context) {
    private val file = File(context.filesDir, "playlists.json")

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    init {
        load()
    }

    fun create(name: String): Playlist {
        val p = Playlist(System.currentTimeMillis(), name, emptyList())
        _playlists.value = _playlists.value + p
        save()
        return p
    }

    fun rename(id: Long, name: String) = edit(id) { it.copy(name = name) }

    fun delete(id: Long) {
        _playlists.value = _playlists.value.filterNot { it.id == id }
        save()
    }

    fun addSongs(id: Long, keys: List<String>) = edit(id) { p ->
        p.copy(songKeys = p.songKeys + keys.filterNot { it in p.songKeys })
    }

    fun removeSong(id: Long, key: String) = edit(id) { p ->
        p.copy(songKeys = p.songKeys - key)
    }

    /** Renvoie true si le morceau est maintenant en favori. */
    fun toggleFavorite(key: String): Boolean {
        val current = _favorites.value
        val nowFavorite = key !in current
        _favorites.value = if (nowFavorite) LinkedHashSet(current + key) else LinkedHashSet(current - key)
        save()
        return nowFavorite
    }

    private fun edit(id: Long, transform: (Playlist) -> Playlist) {
        _playlists.value = _playlists.value.map { if (it.id == id) transform(it) else it }
        save()
    }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText())
            val favs = LinkedHashSet<String>()
            root.optJSONArray("favorites")?.let { arr ->
                for (i in 0 until arr.length()) favs += arr.getString(i)
            }
            val lists = ArrayList<Playlist>()
            root.optJSONArray("playlists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val songs = o.optJSONArray("songs")
                    val keys = ArrayList<String>()
                    if (songs != null) for (j in 0 until songs.length()) keys += songs.getString(j)
                    lists += Playlist(o.getLong("id"), o.getString("name"), keys)
                }
            }
            _favorites.value = favs
            _playlists.value = lists
        }
    }

    @Synchronized
    private fun save() {
        runCatching {
            val root = JSONObject()
            root.put("favorites", JSONArray(_favorites.value.toList()))
            val arr = JSONArray()
            for (p in _playlists.value) {
                arr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("songs", JSONArray(p.songKeys))
                )
            }
            root.put("playlists", arr)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }
}
