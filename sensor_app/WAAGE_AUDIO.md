# Wasserwaagen-Sprachset (MP3)

Die 56 Aufnahmen aus `WASSERWAAGE_FRECH.zip` liegen als `A01.mp3` … `A56.mp3` unter
`app/src/main/assets/waage/`. Die Zuordnung `A01` … `A56` entspricht der Spalte `ID` in
`app/src/main/assets/waage/audio_manifest.csv` (Originaldateiname dort in `Dateiname`).
Das Manifest ist unverändert aus der Transkription übernommen; die App führt denselben
Wortlaut, dieselbe Intensität und denselben Modus in `brain/LevelAudio.kt`.

## Ablauf

1. `LevelJudge` (`brain/Level.kt`) wählt für seinen Auslöser zuerst eine Aufnahme über
   `LevelAudio.pick(trigger, stufe, ratedR)`.
2. Die Antwort (`AIResponse`) trägt dann `voiceAsset = "waage/Axx.mp3"` und den exakten
   Transkriptionstext (der auch im Wasserwaagen-Bildschirm angezeigt wird).
3. `AssistantViewModel.present()` spielt die MP3 über `VoiceOut.playClip(...)` ab
   (`MediaPlayer`, Kopie aus den Assets in den Cache, Mundbewegung über einen weichen
   Pegelrhythmus). Schlägt das Starten fehl, wird auf TTS mit demselben Text ausgewichen.
4. Gibt es für einen Auslöser (im aktuellen Modus) keine Aufnahme, liefert `LevelAudio.pick`
   `null` und `LevelJudge` nutzt wie bisher die TTS-Sprüche aus `sprueche.txt`
   (`WAAGE_…`). Das betrifft `KONTER`, `NULL`, `EXTREM`, `KABEL`, `LOT_HALTEN` sowie
   `FALL`/`VERLOREN` im Normalmodus.

Innerhalb eines Auslösers werden die Aufnahmen wie aus einem Beutel gezogen (keine
Wiederholung, bis alle dran waren). Direkte Wiederholungen und die Dubletten-Paare
`A06`/`A22`, `A30`/`A31`, `A32`/`A37` werden nie direkt hintereinander abgespielt.

## Zuordnung der Aufnahmen zu den Auslösern

| Auslöser (`LevelJudge`) | Normalmodus | zusätzlich nur bei Persönlichkeit `rated_r` |
|---|---|---|
| `START` (Modus gestartet) | A25, A13, A11 | – |
| `ENDE` (Modus beendet) | A44 | – |
| `SCHIEF` Stufe 1 (erste Fehlversuche) | A04, A06, A21, A22, A23, A31 | – |
| `SCHIEF` Stufe 2 (deutlich) | A05, A09, A10, A14, A17, A18, A20, A26, A29, A30, A35 | – |
| `SCHIEF` Stufe 3 (eskaliert) | A05, A09, A10, A14, A17, A18, A20, A26, A29, A30, A35 | A08, A15, A56 (gemischt mit den Normal-Sprüchen) |
| `KNAPP` (fast im Lot, 0,6–2°) | A52, A53 | – |
| `RECHTS` (rechte Seite zu hoch) | A32, A37, A54 | – |
| `LINKS` (linke Seite zu hoch) | A02 | – |
| `LOT_SCHNELL` (in den ersten 10 s im Lot) | A16 | A51 |
| `LOT` (2 s im Lot) | A16 (Gewicht 3), A19 (Gewicht 1) | A51 (Gewicht 3) |
| `VERLOREN` (war im Lot, wieder verstellt) | – (TTS) | A50 |
| `SCHUETTELN` (geschüttelt) | A27, A33, A38, A46, A12, A41 | A28, A55 |
| `ZAPPELN` (unruhig/gedreht, Rotation > 0,25) | A12, A41 | A55 |
| `HOCHKANT` (hochkant gehalten) | A49, A33 | – |
| `UNTEN` (Display nach unten) | A48, A24 | A47 |
| `DUNKEL` (beim Messen dunkel) | A45 | – |
| `FALL` (fallen gelassen) | – (TTS) | A40 |
| `SCHLAG` (Stoß/Schlag) | A41 | A28, A55 |
| `LANGE` (eine Minute ohne Erfolg) | A03, A07, A34, A36, A39 | A01 |
| `GELABER` (dazwischenreden) | A43 | – |

### Modus-Regeln

- Die 11 Nur-RATED_R-Aufnahmen (A01, A08, A15, A28, A40, A42, A47, A50, A51, A55, A56)
  werden **nur** abgespielt, wenn die Persönlichkeit auf `Rated R` (`rated_r`) steht.
  Im Normalmodus bleiben sie auch dann gesperrt, wenn ein Auslöser sonst keine Aufnahme hat.
- Im `rated_r`-Modus laufen die normaltauglichen Aufnahmen weiter mit; die harten
  Aufnahmen werden zugemischt (bei `SCHIEF` erst ab Stufe 3, gewichtet 2:1 gegenüber den
  deutlichen Sprüchen). So kommt nicht sofort bei jedem Trigger der extremste Satz.
- `A42` („Heiliger Scheiße!“) ist laut Manifest in Wortlaut und Auslöser unklar und wird
  deshalb **nicht automatisch** abgespielt (`auto = false` in `LevelAudio.kt`). Die Datei
  ist als Asset vorhanden und kann nach Prüfung freigeschaltet werden.
- `A19` („Ist es denn wahr?“) hat einen nicht belegten Auslöser und läuft nur mit niedriger
  Gewichtung innerhalb von `LOT`.
- Richtungssemantik wie in `sprueche.txt`: `RECHTS` = rechte Seite ist zu hoch (rechts
  runter), `LINKS` = linke Seite ist zu hoch. Die „rechts“-Aufnahmen (A32, A37, A54) und
  die „links“-Aufnahme (A02) werden nie gemischt.

## Tests und Pflege

- `LevelAudioTest` prüft, dass `LevelAudio.kt` und `audio_manifest.csv` in Wortlaut,
  Intensität und Modus übereinstimmen, dass alle 56 MP3-Dateien vorhanden sind, dass im
  Normalmodus nie eine R-Aufnahme läuft, dass A42 nie automatisch kommt und dass die
  Dubletten nicht direkt hintereinander laufen.
- `LevelTest` prüft die Auslöser des `LevelJudge` mit Aufnahmen und den TTS-Fallback.
- Neue oder geänderte Aufnahmen: MP3 als `assets/waage/Axx.mp3` ablegen, Manifest-Zeile
  und `LevelAudio.clips` angleichen und die Aufnahme in `LevelAudio.pools` einem Auslöser
  zuordnen.
