#!/bin/bash
# Test de fumée : installe l'APK sur un émulateur, ajoute de la musique de test,
# navigue dans l'appli et enregistre des captures d'écran + les journaux.
set -x
OUT=test-out
PKG=fr.xennoc.mamusique
mkdir -p "$OUT" tmpmusic
exec 2> "$OUT/trace.txt"

shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
tap() { # tap <attribut> <valeur>
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null
  adb pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null
  local pos
  pos=$(python3 .github/scripts/find.py "$OUT/ui.xml" "$1" "$2") || { echo "introuvable: $1=$2" >> "$OUT/steps.txt"; return 1; }
  echo "tap $1=$2 -> $pos" >> "$OUT/steps.txt"
  adb shell input tap $pos
}

# --- Musique de test ---
ffmpeg -loglevel error -f lavfi -i "color=c=0x8844cc:s=600x600" -frames:v 1 tmpmusic/cover.png
ffmpeg -loglevel error -f lavfi -i "sine=frequency=440:duration=40" -i tmpmusic/cover.png \
  -map 0:a -map 1:v -c:a flac -c:v png -disposition:v attached_pic \
  -metadata title="Chanson test" -metadata artist="Artiste Test" -metadata album="Album Test" -metadata track=1 \
  tmpmusic/01.flac
ffmpeg -loglevel error -f lavfi -i "sine=frequency=660:duration=40" -c:a flac \
  -metadata title="One More Time" -metadata artist="Daft Punk" -metadata album="Discovery" -metadata track=1 \
  tmpmusic/dp.flac
ffmpeg -loglevel error -f lavfi -i "sine=frequency=550:duration=40" -c:a libmp3lame -b:a 192k \
  -metadata title="Formidable" -metadata artist="Stromae" -metadata album="Racine carrée" -metadata track=3 \
  tmpmusic/st.mp3

adb shell mkdir -p /sdcard/Music/MaMusique/Test /sdcard/Music/MaMusique/Daft
adb push tmpmusic/01.flac /sdcard/Music/MaMusique/Test/
adb push tmpmusic/dp.flac /sdcard/Music/MaMusique/Daft/
adb push tmpmusic/st.mp3 /sdcard/Music/MaMusique/
adb shell ls -laR /sdcard/Music > "$OUT/ls_music.txt" 2>&1
for f in Test/01.flac Daft/dp.flac st.mp3; do
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/MaMusique/$f" > /dev/null || true
done
adb shell content call --method scan_volume --uri content://media --arg external_primary >> "$OUT/scan.txt" 2>&1 || true
sleep 15
adb shell content query --uri content://media/external/audio/media --projection _display_name:relative_path > "$OUT/mediastore.txt" || true

# --- Installation et lancement ---
adb install -r MaMusique.apk > "$OUT/install.txt" 2>&1
adb shell pm grant $PKG android.permission.READ_MEDIA_AUDIO
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n $PKG/.MainActivity
sleep 12
shot 01-titres
if tap text "Actualiser"; then
  sleep 15
  shot 01b-apres-actualiser
fi

tap text "Lecture"
sleep 5
shot 02-lecture
adb shell dumpsys media_session > "$OUT/media_session_playing.txt"

tap text "Albums"
sleep 20
shot 03-albums

tap text "Artistes"
sleep 3
shot 04-artistes

tap text "Chanson test"
sleep 3
shot 05-lecteur

adb shell input keyevent KEYCODE_BACK
sleep 1
tap content-desc "Réglages"
sleep 2
shot 06-reglages
adb shell input keyevent KEYCODE_BACK

tap content-desc "Rechercher"
sleep 2
adb shell input text "daft"
sleep 2
shot 07-recherche

adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell cmd statusbar expand-notifications
sleep 3
shot 08-notification
adb shell dumpsys media_session > "$OUT/media_session_background.txt"

adb shell run-as $PKG ls -la files/artwork > "$OUT/artwork_files.txt" 2>&1 || true
adb logcat -d > "$OUT/logcat.txt"
grep -n -E "FATAL EXCEPTION|AndroidRuntime" -A 40 "$OUT/logcat.txt" > "$OUT/crash.txt" || echo "aucun crash" > "$OUT/crash.txt"
grep -i -E "mamusique|exoplayer|MediaSession" "$OUT/logcat.txt" | tail -300 > "$OUT/app_log.txt" || true
exit 0
