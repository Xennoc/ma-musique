package fr.xennoc.mamusique.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.xennoc.mamusique.MusicViewModel
import fr.xennoc.mamusique.data.Song

sealed interface Screen {
    data object Songs : Screen
    data object Albums : Screen
    data object Artists : Screen
    data object Playlists : Screen
    data class AlbumDetail(val key: String) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    data object Search : Screen
    data object Settings : Screen
}

private data class Tab(val label: String, val icon: ImageVector, val screen: Screen)

private val tabs = listOf(
    Tab("Titres", AppIcons.MusicNote, Screen.Songs),
    Tab("Albums", AppIcons.Album, Screen.Albums),
    Tab("Artistes", AppIcons.Person, Screen.Artists),
    Tab("Playlists", AppIcons.QueueMusic, Screen.Playlists),
)

@Composable
fun MusicApp(vm: MusicViewModel, onRequestPermission: () -> Unit, onOpenAppSettings: () -> Unit) {
    val hasPermission by vm.hasPermission.collectAsState()
    CompositionLocalProvider(LocalArtwork provides vm.artwork) {
        if (hasPermission) MainScreen(vm) else PermissionScreen(onRequestPermission, onOpenAppSettings)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(vm: MusicViewModel) {
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val stack = remember { mutableStateListOf<Screen>() }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var pickPlaylistFor by remember { mutableStateOf<List<Song>?>(null) }
    val player by vm.player.collectAsState()
    val favorites by vm.playlists.favorites.collectAsState()

    val current = stack.lastOrNull() ?: tabs[tabIndex].screen
    fun open(screen: Screen) { stack.add(screen) }
    fun back() { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }

    BackHandler(enabled = showPlayer || stack.isNotEmpty()) {
        if (showPlayer) showPlayer = false else back()
    }

    val menu: SongMenu = { song ->
        listOf(
            MenuAction("Lire ensuite") { vm.playNext(song) },
            MenuAction("Ajouter à la file d'attente") { vm.addToQueue(song) },
            MenuAction("Ajouter à une playlist…") { pickPlaylistFor = listOf(song) },
            MenuAction(if (song.key in favorites) "Retirer des favoris" else "Ajouter aux favoris") { vm.toggleFavorite(song) },
        )
    }

    val title = when (val s = current) {
        Screen.Search -> "Recherche"
        Screen.Settings -> "Réglages"
        is Screen.AlbumDetail -> "Album"
        is Screen.ArtistDetail -> "Artiste"
        is Screen.PlaylistDetail -> "Playlist"
        else -> if (s == Screen.Songs) "Ma Musique" else tabs[tabIndex].label
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        if (stack.isNotEmpty()) {
                            IconButton(onClick = { back() }) { Icon(AppIcons.ArrowBack, contentDescription = "Retour") }
                        }
                    },
                    actions = {
                        if (current != Screen.Search) {
                            IconButton(onClick = { open(Screen.Search) }) { Icon(AppIcons.Search, contentDescription = "Rechercher") }
                        }
                        if (current != Screen.Settings) {
                            IconButton(onClick = { open(Screen.Settings) }) { Icon(AppIcons.Settings, contentDescription = "Réglages") }
                        }
                    },
                )
            },
            bottomBar = {
                Column {
                    MiniPlayer(
                        state = player,
                        onOpen = { showPlayer = true },
                        onToggle = vm::togglePlay,
                        onNext = vm::next,
                    )
                    NavigationBar {
                        tabs.forEachIndexed { index, tab ->
                            NavigationBarItem(
                                selected = stack.isEmpty() && tabIndex == index,
                                onClick = {
                                    tabIndex = index
                                    stack.clear()
                                },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                val openSettings = { open(Screen.Settings) }
                when (val s = current) {
                    Screen.Songs -> SongsScreen(vm, menu, openSettings)
                    Screen.Albums -> AlbumsScreen(vm, { open(Screen.AlbumDetail(it.key)) }, openSettings)
                    Screen.Artists -> ArtistsScreen(vm, { open(Screen.ArtistDetail(it.name)) }, openSettings)
                    Screen.Playlists -> PlaylistsScreen(vm) { open(Screen.PlaylistDetail(it)) }
                    is Screen.AlbumDetail -> AlbumDetailScreen(vm, s.key, menu) { open(Screen.ArtistDetail(it)) }
                    is Screen.ArtistDetail -> ArtistDetailScreen(vm, s.name, menu) { open(Screen.AlbumDetail(it.key)) }
                    is Screen.PlaylistDetail -> PlaylistDetailScreen(vm, s.id, menu) { back() }
                    Screen.Search -> SearchScreen(
                        vm,
                        menu,
                        onAlbum = { open(Screen.AlbumDetail(it.key)) },
                        onArtist = { open(Screen.ArtistDetail(it.name)) },
                    )
                    Screen.Settings -> SettingsScreen(vm)
                }
            }
        }

        AnimatedVisibility(
            visible = showPlayer && player.currentSong != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            PlayerScreen(vm, player, favorites, onClose = { showPlayer = false })
        }
    }

    pickPlaylistFor?.let { songs ->
        AddToPlaylistDialog(
            vm = vm,
            onDismiss = { pickPlaylistFor = null },
            onPick = { id ->
                vm.addToPlaylist(id, songs)
                pickPlaylistFor = null
            },
        )
    }
}

@Composable
private fun AddToPlaylistDialog(vm: MusicViewModel, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val playlists by vm.playlists.playlists.collectAsState()
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter à une playlist") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                playlists.forEach { p ->
                    Text(
                        p.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(p.id) }
                            .padding(vertical = 12.dp),
                    )
                }
                if (playlists.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("Nouvelle playlist") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = newName.isNotBlank(),
                onClick = { onPick(vm.playlists.create(newName.trim()).id) },
            ) { Text("Créer et ajouter") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconTile(AppIcons.MusicNote, Modifier.size(80.dp))
        Spacer(Modifier.height(24.dp))
        Text("Bienvenue dans Ma Musique", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Pour afficher ta bibliothèque, l'appli a besoin d'accéder aux fichiers audio de ton téléphone.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text("Autoriser l'accès") }
        TextButton(onClick = onOpenSettings) { Text("Ouvrir les réglages de l'appli") }
    }
}
