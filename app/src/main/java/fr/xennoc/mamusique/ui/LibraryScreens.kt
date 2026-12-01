package fr.xennoc.mamusique.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.xennoc.mamusique.MusicViewModel
import fr.xennoc.mamusique.data.Album
import fr.xennoc.mamusique.data.Artist
import fr.xennoc.mamusique.data.Song
import fr.xennoc.mamusique.data.norm

typealias SongMenu = (Song) -> List<MenuAction>

fun folderLabel(folder: String?): String = folder?.trimEnd('/') ?: "Tous les dossiers"

fun titres(n: Int): String = if (n > 1) "$n titres" else "$n titre"

// ---------------------------------------- Titres -------------------------------------------

@Composable
fun SongsScreen(vm: MusicViewModel, menu: SongMenu, onOpenSettings: () -> Unit) {
    val library by vm.library.collectAsState()
    val player by vm.player.collectAsState()
    val songs = library.songs
    if (songs.isEmpty()) {
        EmptyLibrary(vm, onOpenSettings)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(titres(songs.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                PlayButtons(onPlay = { vm.playSongs(songs) }, onShuffle = { vm.playSongs(songs, shuffle = true) })
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
            SongRow(
                song = song,
                isCurrent = player.currentSong?.id == song.id,
                onClick = { vm.playSongs(songs, index) },
                actions = menu(song),
            )
        }
    }
}

@Composable
fun EmptyLibrary(vm: MusicViewModel, onOpenSettings: () -> Unit) {
    val loading by vm.loading.collectAsState()
    val folder by vm.folder.collectAsState()
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("Analyse de ta musique…")
            return@Column
        }
        IconTile(AppIcons.Folder, Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text("Aucune musique trouvée", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Copie tes fichiers audio (FLAC, MP3, M4A, OGG…) dans le dossier « ${folderLabel(folder)} » " +
                "de ton téléphone, puis appuie sur Actualiser.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = { vm.refresh(rescan = true) }) { Text("Actualiser") }
        TextButton(onClick = onOpenSettings) { Text("Choisir un autre dossier") }
    }
}

// ---------------------------------------- Albums -------------------------------------------

@Composable
fun AlbumsScreen(vm: MusicViewModel, onOpen: (Album) -> Unit, onOpenSettings: () -> Unit) {
    val library by vm.library.collectAsState()
    if (library.albums.isEmpty()) {
        EmptyLibrary(vm, onOpenSettings)
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(140.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(library.albums, key = { it.key }) { album ->
            AlbumCard(album, Modifier.fillMaxWidth()) { onOpen(album) }
        }
    }
}

@Composable
fun AlbumCard(album: Album, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Artwork(album.cover, Modifier.fillMaxWidth().aspectRatio(1f), sizePx = 400, corner = 10.dp)
        Spacer(Modifier.height(6.dp))
        Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AlbumDetailScreen(vm: MusicViewModel, key: String, menu: SongMenu, onArtist: (String) -> Unit) {
    val library by vm.library.collectAsState()
    val player by vm.player.collectAsState()
    val album = library.albums.firstOrNull { it.key == key }
    if (album == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Album introuvable") }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(album.cover, Modifier.size(240.dp), sizePx = 720, corner = 12.dp)
                Spacer(Modifier.height(16.dp))
                Text(album.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    album.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onArtist(album.artist) }.padding(4.dp),
                )
                val details = listOfNotNull(
                    album.year.takeIf { it > 0 }?.toString(),
                    titres(album.songs.size),
                ).joinToString(" · ")
                Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                PlayButtons(onPlay = { vm.playSongs(album.songs) }, onShuffle = { vm.playSongs(album.songs, shuffle = true) })
            }
        }
        itemsIndexed(album.songs, key = { _, s -> s.id }) { index, song ->
            SongRow(
                song = song,
                isCurrent = player.currentSong?.id == song.id,
                onClick = { vm.playSongs(album.songs, index) },
                actions = menu(song),
                trackNumber = song.trackNumber,
                subtitle = song.artist,
            )
        }
    }
}

// --------------------------------------- Artistes ------------------------------------------

@Composable
fun ArtistsScreen(vm: MusicViewModel, onOpen: (Artist) -> Unit, onOpenSettings: () -> Unit) {
    val library by vm.library.collectAsState()
    if (library.artists.isEmpty()) {
        EmptyLibrary(vm, onOpenSettings)
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(library.artists, key = { it.name }) { artist ->
            ListRow(
                title = artist.name,
                subtitle = "${artist.albums.size} album${if (artist.albums.size > 1) "s" else ""} · ${titres(artist.songs.size)}",
                onClick = { onOpen(artist) },
                leading = { Artwork(artist.songs.first(), Modifier.size(48.dp).clip(CircleShape), sizePx = 144, corner = 24.dp) },
            )
        }
    }
}

@Composable
fun ArtistDetailScreen(vm: MusicViewModel, name: String, menu: SongMenu, onAlbum: (Album) -> Unit) {
    val library by vm.library.collectAsState()
    val player by vm.player.collectAsState()
    val artist = library.artists.firstOrNull { it.name == name }
    if (artist == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Artiste introuvable") }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text(artist.name, style = MaterialTheme.typography.headlineSmall)
                Text(titres(artist.songs.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                PlayButtons(onPlay = { vm.playSongs(artist.songs) }, onShuffle = { vm.playSongs(artist.songs, shuffle = true) })
            }
        }
        if (artist.albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(artist.albums, key = { it.key }) { album ->
                        AlbumCard(album, Modifier.width(140.dp)) { onAlbum(album) }
                    }
                }
            }
        }
        item { SectionTitle("Titres") }
        itemsIndexed(artist.songs, key = { _, s -> s.id }) { index, song ->
            SongRow(
                song = song,
                isCurrent = player.currentSong?.id == song.id,
                onClick = { vm.playSongs(artist.songs, index) },
                actions = menu(song),
                subtitle = song.album,
            )
        }
    }
}

// --------------------------------------- Playlists -----------------------------------------

const val FAVORITES_ID = -1L

@Composable
fun PlaylistsScreen(vm: MusicViewModel, onOpen: (Long) -> Unit) {
    val playlists by vm.playlists.playlists.collectAsState()
    val favorites by vm.playlists.favorites.collectAsState()
    var creating by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            OutlinedButton(onClick = { creating = true }, modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Icon(AppIcons.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Nouvelle playlist")
            }
        }
        item {
            ListRow(
                title = "Favoris",
                subtitle = titres(favorites.size),
                onClick = { onOpen(FAVORITES_ID) },
                leading = { IconTile(AppIcons.Favorite) },
            )
        }
        items(playlists, key = { it.id }) { p ->
            ListRow(
                title = p.name,
                subtitle = titres(p.songKeys.size),
                onClick = { onOpen(p.id) },
                leading = { IconTile(AppIcons.QueueMusic) },
            )
        }
        if (playlists.isEmpty()) {
            item {
                Text(
                    "Astuce : le menu ⋮ à côté d'un titre permet de l'ajouter à une playlist.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
    if (creating) {
        NameDialog(
            title = "Nouvelle playlist",
            initial = "",
            confirmLabel = "Créer",
            onConfirm = { vm.playlists.create(it); creating = false },
            onDismiss = { creating = false },
        )
    }
}

@Composable
fun PlaylistDetailScreen(vm: MusicViewModel, id: Long, menu: SongMenu, onDeleted: () -> Unit) {
    val library by vm.library.collectAsState()
    val player by vm.player.collectAsState()
    val playlists by vm.playlists.playlists.collectAsState()
    val favorites by vm.playlists.favorites.collectAsState()
    var renaming by remember { mutableStateOf(false) }

    val isFavorites = id == FAVORITES_ID
    val playlist = playlists.firstOrNull { it.id == id }
    if (!isFavorites && playlist == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Playlist introuvable") }
        return
    }
    val name = if (isFavorites) "Favoris" else playlist!!.name
    val keys = if (isFavorites) favorites.toList() else playlist!!.songKeys
    val songs = keys.mapNotNull { library.byKey[it] }
    val missing = keys.size - songs.size

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.headlineSmall)
                        Text(titres(songs.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!isFavorites) {
                        OverflowMenu(
                            listOf(
                                MenuAction("Renommer") { renaming = true },
                                MenuAction("Supprimer la playlist") { vm.playlists.delete(id); onDeleted() },
                            )
                        )
                    }
                }
                if (missing > 0) {
                    Text(
                        "$missing titre(s) introuvable(s) dans le dossier actuel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (songs.isNotEmpty()) {
                    PlayButtons(onPlay = { vm.playSongs(songs) }, onShuffle = { vm.playSongs(songs, shuffle = true) })
                } else {
                    Text(
                        if (isFavorites) "Ajoute des favoris avec le cœur dans le lecteur ou le menu ⋮ d'un titre."
                        else "Ajoute des titres avec le menu ⋮ à côté d'un morceau.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        itemsIndexed(songs, key = { _, s -> s.key }) { index, song ->
            val remove = if (isFavorites) MenuAction("Retirer des favoris") { vm.toggleFavorite(song) }
            else MenuAction("Retirer de la playlist") { vm.playlists.removeSong(id, song.key) }
            SongRow(
                song = song,
                isCurrent = player.currentSong?.id == song.id,
                onClick = { vm.playSongs(songs, index) },
                actions = listOf(remove) + menu(song).filterNot { isFavorites && it.label.contains("favoris") },
            )
        }
    }
    if (renaming && playlist != null) {
        NameDialog(
            title = "Renommer",
            initial = playlist.name,
            confirmLabel = "Renommer",
            onConfirm = { vm.playlists.rename(id, it); renaming = false },
            onDismiss = { renaming = false },
        )
    }
}

// --------------------------------------- Recherche -----------------------------------------

@Composable
fun SearchScreen(vm: MusicViewModel, menu: SongMenu, onAlbum: (Album) -> Unit, onArtist: (Artist) -> Unit) {
    val library by vm.library.collectAsState()
    val player by vm.player.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp).focusRequester(focus),
            placeholder = { Text("Titre, artiste, album…") },
            singleLine = true,
            leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(AppIcons.Close, contentDescription = "Effacer") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        val q = norm(query)
        if (q.isEmpty()) {
            Text(
                "Tape quelques lettres pour chercher dans ta musique.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
            return@Column
        }
        val artists = remember(q, library) { library.artists.filter { norm(it.name).contains(q) }.take(5) }
        val albums = remember(q, library) {
            library.albums.filter { norm(it.name).contains(q) || norm(it.artist).contains(q) }.take(10)
        }
        val songs = remember(q, library) {
            library.songs.filter { norm(it.title).contains(q) || norm(it.artist).contains(q) || norm(it.album).contains(q) }
        }
        if (artists.isEmpty() && albums.isEmpty() && songs.isEmpty()) {
            Text("Aucun résultat", modifier = Modifier.padding(16.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (artists.isNotEmpty()) {
                item { SectionTitle("Artistes") }
                items(artists, key = { "ar:" + it.name }) { a ->
                    ListRow(
                        title = a.name,
                        subtitle = titres(a.songs.size),
                        onClick = { onArtist(a) },
                        leading = { Artwork(a.songs.first(), Modifier.size(44.dp), sizePx = 144, corner = 22.dp) },
                    )
                }
            }
            if (albums.isNotEmpty()) {
                item { SectionTitle("Albums") }
                items(albums, key = { "al:" + it.key }) { a ->
                    ListRow(
                        title = a.name,
                        subtitle = a.artist,
                        onClick = { onAlbum(a) },
                        leading = { Artwork(a.cover, Modifier.size(44.dp), sizePx = 144, corner = 6.dp) },
                    )
                }
            }
            if (songs.isNotEmpty()) {
                item { SectionTitle("Titres") }
                itemsIndexed(songs, key = { _, s -> "s:" + s.id }) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = player.currentSong?.id == song.id,
                        onClick = { vm.playSongs(songs, index) },
                        actions = menu(song),
                    )
                }
            }
        }
    }
}

