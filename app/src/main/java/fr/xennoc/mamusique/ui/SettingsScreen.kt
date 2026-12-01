package fr.xennoc.mamusique.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.xennoc.mamusique.BuildConfig
import fr.xennoc.mamusique.MusicViewModel
import fr.xennoc.mamusique.data.Prefs

@Composable
fun SettingsScreen(vm: MusicViewModel) {
    val folder by vm.folder.collectAsState()
    val library by vm.library.collectAsState()
    val online by vm.onlineArtwork.collectAsState()
    val progress by vm.artworkProgress.collectAsState()
    val loading by vm.loading.collectAsState()
    var folderDialog by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Bibliothèque", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        SettingCard {
            Text("Dossier de musique", style = MaterialTheme.typography.titleSmall)
            Text(folderLabel(folder), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
            Text(
                "${titres(library.songs.size)} · ${library.albums.size} album${if (library.albums.size > 1) "s" else ""} (sous-dossiers compris)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { folderDialog = true }) { Text("Changer") }
                Button(enabled = !loading, onClick = { vm.refresh(rescan = true) }) {
                    Text(if (loading) "Analyse…" else "Actualiser")
                }
            }
        }

        Text("Pochettes", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        SettingCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Chercher les pochettes sur internet", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "La pochette intégrée au fichier est utilisée en priorité. Sinon : MusicBrainz / Cover Art Archive, puis iTunes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = online, onCheckedChange = vm::setOnlineArtwork)
            }
            val p = progress
            if (p != null) {
                LinearProgressIndicator(
                    progress = { if (p.second > 0) p.first.toFloat() / p.second else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${p.first} / ${p.second}", style = MaterialTheme.typography.bodySmall)
            } else {
                Button(enabled = online && library.songs.isNotEmpty(), onClick = vm::downloadAllArtwork) {
                    Text("Récupérer toutes les pochettes maintenant")
                }
            }
            TextButton(onClick = vm::retryMissingArtwork) { Text("Réessayer les pochettes introuvables") }
        }

        Text("Ajouter de la musique", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        SettingCard {
            Text(
                "1. Branche ton téléphone à l'ordinateur (mode « Transfert de fichiers »).\n" +
                    "2. Copie tes fichiers dans « ${folderLabel(folder)} », idéalement un sous-dossier par album.\n" +
                    "3. Reviens ici et appuie sur Actualiser.\n\n" +
                    "Formats lus : FLAC, MP3, M4A/AAC/ALAC, OGG, OPUS, WAV. Le FLAC est conseillé : aucune perte de qualité.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Text(
            "Ma Musique ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    if (folderDialog) {
        FolderDialog(vm, folder, onDismiss = { folderDialog = false })
    }
}

@Composable
private fun FolderDialog(vm: MusicViewModel, current: String?, onDismiss: () -> Unit) {
    val options by produceState<List<Pair<String, Int>>?>(initialValue = null) { value = vm.folderOptions() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dossier de musique") },
        text = {
            val list = options
            if (list == null) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        FolderOption("Tous les dossiers", "Toute la musique du téléphone", current == null) {
                            vm.setFolder(null); onDismiss()
                        }
                    }
                    if (list.none { it.first.equals(Prefs.DEFAULT_FOLDER, ignoreCase = true) }) {
                        item {
                            FolderOption(folderLabel(Prefs.DEFAULT_FOLDER), "Dossier conseillé (vide pour l'instant)", current == Prefs.DEFAULT_FOLDER) {
                                vm.setFolder(Prefs.DEFAULT_FOLDER); onDismiss()
                            }
                        }
                    }
                    items(list, key = { it.first }) { (path, count) ->
                        FolderOption(folderLabel(path), titres(count), path.equals(current, ignoreCase = true)) {
                            vm.setFolder(path); onDismiss()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun FolderOption(label: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
