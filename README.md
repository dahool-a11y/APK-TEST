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
