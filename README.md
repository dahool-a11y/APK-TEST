# Weihnachtsabend – Android-App

Offline-Geschenke-Quiz für den Heiligen Abend (Lettisch/Englisch) als Android-App.
Die Web-App liegt unter `app/src/main/assets/www/` und läuft in einem WebView,
ganz ohne Internet-Berechtigung.

## APK herunterladen
Nach jedem Push auf diesen Branch baut GitHub Actions die APK automatisch:
**Releases → „Weihnachtsabend APK (aktuell)" → `Weihnachtsabend.apk`**
(alternativ: Actions → letzter Lauf → Artifact).

Auf dem Handy installieren (ggf. „Unbekannte Apps installieren" erlauben).

## Lokal bauen
`./gradlew assembleRelease` (Android SDK + JDK 17 nötig).
Die APK liegt dann in `app/build/outputs/apk/release/`.

## Auf den Fernseher übertragen
In der App oben auf das **TV-Symbol** tippen → „Übertragung starten". Die App zeigt eine Adresse
(z. B. `http://192.168.1.20:8080/?tv=1`). Diese im **Browser des Fernsehers** öffnen
(Handy und TV im selben WLAN), dort einmal OK/Enter drücken – fertig. Der Fernseher zeigt alle
Ansichten samt Roulette, Feuerwerk und Ton live mit; bedient wird weiter am Handy.
Die Übertragung läuft nur, solange sie in der App aktiv ist (Bildschirm bleibt dann an).
