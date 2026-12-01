# Ma Musique

Lecteur de musique Android personnel, sans abonnement : il lit les fichiers audio
(FLAC, MP3, M4A/ALAC, OGG, OPUS, WAV) rangés dans un dossier du téléphone.

## Installer

1. Sur le téléphone, ouvre la page **Releases** de ce dépôt et télécharge `MaMusique.apk`.
2. Ouvre le fichier. Android demande d'autoriser l'installation depuis ton navigateur : accepte.
3. Lance **Ma Musique** et autorise l'accès aux fichiers audio.

Les nouvelles versions s'installent par-dessus l'ancienne (playlists et favoris conservés).

## Ajouter de la musique

Copie tes fichiers dans `Music/MaMusique/` sur le téléphone (un sous-dossier par album
conseillé), puis appuie sur **Actualiser** dans les réglages. Le dossier peut être changé
dans les réglages.

## Fonctions

- Bibliothèque par titres, albums, artistes, recherche
- Playlists et favoris
- Lecture en arrière-plan, notification et écran verrouillé, casque Bluetooth
- Lecture aléatoire, répétition, file d'attente
- Pochettes : image intégrée au fichier, sinon MusicBrainz / Cover Art Archive, puis iTunes

## Compilation

Chaque envoi sur `main` déclenche GitHub Actions (`.github/workflows/build.yml`), qui compile
l'APK signé et publie une nouvelle release.
