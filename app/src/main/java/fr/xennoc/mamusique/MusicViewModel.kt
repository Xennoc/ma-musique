package fr.xennoc.mamusique

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import fr.xennoc.mamusique.data.ArtworkRepository
import fr.xennoc.mamusique.data.Library
import fr.xennoc.mamusique.data.MusicRepository
import fr.xennoc.mamusique.data.PlaylistStore
import fr.xennoc.mamusique.data.Prefs
import fr.xennoc.mamusique.data.Song
import fr.xennoc.mamusique.data.UNKNOWN_ALBUM
import fr.xennoc.mamusique.data.UNKNOWN_ARTIST
import fr.xennoc.mamusique.data.buildLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

data class PlayerState(
    val connected: Boolean = false,
    val currentSong: Song? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Song> = emptyList(),
    val queueIndex: Int = -1,
)

class MusicViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    private val repo = MusicRepository(app)
    val artwork = ArtworkRepository(app, prefs)
    val playlists = PlaylistStore(app)

    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _folder = MutableStateFlow(prefs.folder)
    val folder: StateFlow<String?> = _folder.asStateFlow()

    private val _onlineArtwork = MutableStateFlow(prefs.onlineArtwork)
    val onlineArtwork: StateFlow<Boolean> = _onlineArtwork.asStateFlow()

    private val _artworkProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val artworkProgress: StateFlow<Pair<Int, Int>?> = _artworkProgress.asStateFlow()

    private val _player = MutableStateFlow(PlayerState())
    val player: StateFlow<PlayerState> = _player.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var queueCache: List<Song> = emptyList()
    private var refreshJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncPlayer(rebuildQueue = events.contains(Player.EVENT_TIMELINE_CHANGED))
        }
    }

    init {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            syncPlayer(rebuildQueue = true)
        }, ContextCompat.getMainExecutor(app))

        viewModelScope.launch {
            while (isActive) {
                delay(500)
                val c = controller
                if (c != null && c.isPlaying) {
                    _player.update {
                        it.copy(positionMs = c.currentPosition, durationMs = durationOf(c, it.currentSong))
                    }
                }
            }
        }
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onCleared()
    }

    // ------------------------------------ Bibliothèque -------------------------------------

    fun onPermission(granted: Boolean) {
        val wasGranted = _hasPermission.value
        _hasPermission.value = granted
        if (!granted) return
        if (!wasGranted) repo.ensureDefaultFolder()
        refresh()
    }

    fun refresh(rescan: Boolean = false) {
        if (!_hasPermission.value) return
        if (refreshJob?.isActive == true) {
            if (!rescan) return
            refreshJob?.cancel()
        }
        refreshJob = viewModelScope.launch {
            _loading.value = true
            try {
                if (rescan) repo.rescan(prefs.folder)
                val folder = prefs.folder
                val lib = withContext(Dispatchers.IO) { buildLibrary(repo.loadSongs(folder)) }
                _library.value = lib
                syncPlayer(rebuildQueue = true)
                if (rescan) toast("${lib.songs.size} titres dans la bibliothèque")
            } finally {
                _loading.value = false
            }
        }
    }

    suspend fun folderOptions(): List<Pair<String, Int>> = withContext(Dispatchers.IO) { repo.folderCounts() }

    fun setFolder(folder: String?) {
        prefs.folder = folder
        _folder.value = folder
        refreshJob?.cancel()
        refresh()
    }

    // -------------------------------------- Pochettes --------------------------------------

    fun setOnlineArtwork(enabled: Boolean) {
        prefs.onlineArtwork = enabled
        _onlineArtwork.value = enabled
    }

    fun downloadAllArtwork() {
        if (_artworkProgress.value != null) return
        viewModelScope.launch {
            val reps = _library.value.songs.distinctBy { ArtworkRepository.keyFor(it) }
            _artworkProgress.value = 0 to reps.size
            var found = 0
            reps.forEachIndexed { i, song ->
                if (artwork.get(song, allowNetwork = true) != null) found++
                _artworkProgress.value = (i + 1) to reps.size
            }
            _artworkProgress.value = null
            toast("Pochettes : $found trouvées sur ${reps.size}")
        }
    }

    fun retryMissingArtwork() {
        artwork.clearMissingMarkers()
        toast("Les pochettes introuvables seront recherchées à nouveau")
    }

    // --------------------------------------- Lecture ---------------------------------------

    fun playSongs(list: List<Song>, start: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: run { toast("Lecteur en cours de démarrage, réessaie"); return }
        if (list.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        val startIndex = if (shuffle) Random.nextInt(list.size) else start.coerceIn(0, list.lastIndex)
        c.setMediaItems(list.map { toItem(it) }, startIndex, 0L)
        c.prepare()
        c.play()
    }

    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return playSongs(listOf(song))
        c.addMediaItem(c.currentMediaItemIndex + 1, toItem(song))
        toast("Lu juste après")
    }

    fun addToQueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return playSongs(listOf(song))
        c.addMediaItem(toItem(song))
        toast("Ajouté à la file d'attente")
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _player.update { it.copy(positionMs = ms) }
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playQueueIndex(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, 0L)
        c.play()
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    // ------------------------------------- Favoris -----------------------------------------

    fun toggleFavorite(song: Song) {
        val now = playlists.toggleFavorite(song.key)
        toast(if (now) "Ajouté aux favoris" else "Retiré des favoris")
    }

    fun addToPlaylist(playlistId: Long, songs: List<Song>) {
        playlists.addSongs(playlistId, songs.map { it.key })
        toast("Ajouté à la playlist")
    }

    // -------------------------------------- Interne ----------------------------------------

    private fun syncPlayer(rebuildQueue: Boolean) {
        val c = controller ?: return
        if (rebuildQueue) {
            queueCache = (0 until c.mediaItemCount).map { resolve(c.getMediaItemAt(it)) }
        }
        val current = c.currentMediaItem?.let { resolve(it) }
        _player.value = PlayerState(
            connected = true,
            currentSong = current,
            isPlaying = c.isPlaying,
            positionMs = c.currentPosition,
            durationMs = durationOf(c, current),
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = queueCache,
            queueIndex = c.currentMediaItemIndex,
        )
    }

    private fun durationOf(c: MediaController, song: Song?): Long {
        val d = c.duration
        return if (d > 0) d else song?.durationMs ?: 0L
    }

    private fun resolve(item: MediaItem): Song {
        item.mediaId.toLongOrNull()?.let { id -> _library.value.byId[id]?.let { return it } }
        val md = item.mediaMetadata
        return Song(
            id = item.mediaId.toLongOrNull() ?: -1L,
            uri = item.localConfiguration?.uri ?: Uri.EMPTY,
            title = md.title?.toString() ?: "",
            artist = md.artist?.toString() ?: UNKNOWN_ARTIST,
            albumArtist = md.artist?.toString() ?: UNKNOWN_ARTIST,
            album = md.albumTitle?.toString() ?: UNKNOWN_ALBUM,
            albumId = 0L,
            durationMs = 0L,
            track = 0,
            year = 0,
            folder = "",
            fileName = "",
            mimeType = "",
        )
    }

    private fun toItem(song: Song): MediaItem {
        val art = artwork.cachedFile(song)?.let { Uri.fromFile(it) }
        return MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(song.uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(song.uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setAlbumArtist(song.albumArtist)
                    .setArtworkUri(art)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build()
            )
            .build()
    }

    private fun toast(message: String) {
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
    }
}
