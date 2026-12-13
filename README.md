# IRL Cam – Version 0.2

Osmo Action 3 → (Hotspot) → Samsung S10 → (Mobilfunk) → Twitch, mit Chat und Overlays.

## Stand der Prüfung (bitte lesen)
- Geprüft: Der App-Code kompiliert gegen die Android-API (die Streaming-Bibliothek dabei durch Platzhalter ersetzt).
  Der RTMP-Empfang wurde mit einem 720p- und 1080p-Teststream (H.264/AAC) getestet.
- Die APK baut automatisch über GitHub Actions. Neue Funktionen sind jeweils erst nach deinem Test am Handy geprüft.

## 1. Bauen
Fertige APK am Handy laden: https://github.com/dahool-a11y/APK-TEST/releases/tag/irlcam → IRLCam.apk

Oder selbst in Android Studio:
1. ZIP entpacken, in Android Studio (aktuelle Version) "Open" und den Ordner `IRLCam` wählen.
2. Gradle-Sync abwarten (lädt beim ersten Mal einiges herunter). Fehlt das SDK 36, auf "Install" klicken.
3. S10: Einstellungen → Telefoninfo → Softwareinformationen → 7× auf "Buildnummer" tippen,
   dann Entwickleroptionen → USB-Debugging einschalten.
4. S10 per USB anschließen und in Android Studio auf ▶ klicken.

## 2. Einrichten (Button "Setup")
1. Hotspot am S10 einschalten.
2. Kamera einschalten, DJI Mimo und dji-remote komplett schließen, "Kamera suchen" und Kamera wählen.
3. Hotspot-Name und -Passwort exakt eintragen.
4. Twitch Stream-Key eintragen. Testmodus bleibt zuerst AN.
5. Kanalname für den Chat eintragen.

Der Stream-Key und die Passwörter liegen unverschlüsselt im privaten Speicher der App.

## 3. Streamen
1. "Kamera an" → warten, bis oben "Kamera: Bild da" steht.
2. "LIVE gehen". Im Testmodus auf https://inspector.twitch.tv kontrollieren.
3. Passt alles: Testmodus ausschalten.
4. Zum Beenden: "Stop", dann "Kamera aus".

## 4. Twitch-Anmeldung (optional: selbst schreiben, Zuschauer/Follower/Abos, Töne, Belohnungen)
- Setup → Chat → "Bei Twitch anmelden" → Code auf twitch.tv/activate eingeben und bestätigen → zur App zurück. Der Kanal wird automatisch auf dein Konto gesetzt.
- Die Client-ID der Anwendung "IRL Cam 2" ist in der App eingebaut. Eine eigene (Anwendung bei dev.twitch.tv/console registrieren, Client-Typ: Öffentlich, OAuth Redirect `http://localhost`) kannst du optional im Feld "Eigene Client-ID" eintragen.

## 5. Overlays
- Bild/Logo (PNG mit Transparenz), Texteinblendung (bis 6 Zeilen), Uhrzeit, Chat. Position je Ecke wählbar.
- Eigenes Design als Rahmen: PNG in 1280×720 anlegen, Bildbreite 100 %.
- Variablen im Text: `{bitrate}`, `{dauer}` (ohne Anmeldung), `{zuschauer}`, `{follower}`, `{abos}` (mit Anmeldung).
  Die Legende steht im Setup unter dem Textfeld. Für Abos nach diesem Update einmal ab- und neu anmelden.

## Ton, Vorlesen, Updates
- Der Balken oben rechts zeigt den Pegel des Kameratons.
- Mikrofon-Symbol: grau = Ton geht in den Stream, rot = stumm.
- Lautsprecher-Symbol: grau = aus, grün = Kameraton wird am Handy abgespielt (nur mit Kopfhörer).
- "TTS" liest neue Chatnachrichten vor. Grüne Knöpfe = eingeschaltet. Befehle (!…) und bekannte Bots werden übersprungen. Twitch-Emotes erscheinen im Chat als Bilder (Twitch sowie 7TV, BetterTTV und FrankerFaceZ des Kanals und globale; animierte zeigen das erste Bild) und werden nicht vorgelesen. Unter Setup → Chat kannst du die Sprachausgabe und die Stimme wählen (z. B. Samsung statt Google); beim Antippen einer Stimme hörst du eine Probe.
- Updates: Setup → "Nach Update suchen". Die App prüft nie von selbst und installiert nicht während eines Streams. Beim ersten Mal muss die Installation für IRL Cam erlaubt werden.

## Hochkant

Handy hochkant halten: oben ein kleines Kamerabild mit Kurzstatus, darunter nur der Chat. Zum Bedienen wieder quer drehen. Der Stream selbst bleibt immer im Querformat.

## Beenden und Standby
- Die App läuft auch bei ausgeschaltetem Bildschirm weiter (Benachrichtigung "IRL Cam ist aktiv"). Das braucht Akku.
- Ganz beenden: Setup → unten "App beenden".
- Samsung: Einstellungen → Apps → IRL Cam 2 → Akku → "Nicht eingeschränkt", sonst legt das System sie evtl. schlafen.

## Ton und Bild
- Die App verzögert den Ton automatisch um die Zeit, die das Bild zum Dekodieren braucht.
- Passt es noch nicht: Setup → Kamera → "Ton-Versatz in ms". Früher als empfangen geht nur im Rahmen des Puffers.

## Gegen Ruckeln
- Fehlersuche: Setup → Kamera → "Messwerte zum Kamerabild anzeigen". Die Zeilen (alle 5 s neu) zeigen,
  ob schon der Empfang stockt, die Zeitstempel der Kamera springen oder erst die Ausgabe hakt.
- Setup → Fehlersuche → "Protokoll kopieren": Aussetzer mit Details als Text (ohne Schlüssel und Passwörter).
- Der Chat verbindet sich nach Funklöchern selbst neu; Nachrichten aus der Lücke fehlen dann.
- Setup: Puffer auf 800–1000 ms erhöhen, Kamera-Bitrate auf 3000.
- Hotspot möglichst auf 5 GHz, Kamera nah am Handy.

## Wenn etwas hakt
- Kein Bild: Steht unter der Statuszeile eine Meldung? Handy-IP im Setup prüfen.
  Ersatzweg: "Kamera an" drücken und in dji-remote als RTMP-Ziel die im Setup angezeigte Adresse eintragen.
- Meldung "kein H.264": in der Kamera die Videokompression auf H.264 stellen.
- Zu warm: 720p, Bitrate 3000, Bildschirmhelligkeit runter. Oben wird die Akkutemperatur angezeigt.

## Lizenzen
Kamerasteuerung: dji-remote (MIT, siehe app/src/main/java/com/blumenthal/irlcam/dji/LICENSE-dji-remote.txt),
basierend auf Moblin. Streaming: RootEncoder (Apache 2.0).

## SRT-Relay (z. B. irl.com.de)
- Setup → Twitch → "Über SRT-Relay senden". Adresse im Format `srt://server:port?streamid=…` eintragen, wie sie der Relay vorgibt.
- Den Twitch-Stream-Key trägst du im Relay als Push-Ziel ein, nicht in der App. Chat und Zuschauerzahlen laufen weiter direkt über Twitch.
- Das Video bleibt H.264, weil Twitch kein HEVC annimmt. SRT spart keine Bandbreite, hilft aber bei schwankendem Mobilfunk.
- Schalter aus = direkt zu Twitch (RTMPS) wie bisher.

## Töne bei Ereignissen
- Setup → "Töne bei Ereignissen": je Ereignis (Follower, Abo, Bits, Raid, Kanalpunkte) eine Tondatei vom Handy wählen. Sie wird am Handy abgespielt, nicht in den Stream gemischt.
- Voraussetzung: bei Twitch angemeldet, Kanal = eigener Kanal. Nach diesem Update einmal ab- und neu anmelden (neue Berechtigungen).
- Kanalpunkte, Bits und Abos gibt es nur ab Affiliate. Eigene Belohnungen legst du unter "Kanalpunkte-Belohnungen" an (Name, Kosten); die App erstellt sie in deinem Twitch-Kanal und spielt je Belohnung einen eigenen Ton. Dafür neu anmelden.
- Technik: Twitch EventSub über WebSocket, ohne Abfrage im Minutentakt. Nur aktiv, wenn mindestens ein Ton gewählt ist.

## Akku-Warnung
- Warnt ab 20 % (einstellbar) für Handy und Kamera: Warnton, Durchsage mit der Handy-Stimme, Zeile im Chat. Wiederholt bei jedem weiteren Abfall um 5 Punkte und alle 5 Minuten.
- Die Durchsage kommt von der App, nicht aus dem Chat. Zuschauer können sie nicht fälschen, der Warnton fehlt dort.
- Stumme Alerts (Glocke) unterdrücken Ton und Durchsage, die Chat-Zeile bleibt.

## Ton bei ausgeschaltetem Bildschirm
- Das Protokoll (Fehlersuche) notiert "Vorschau getrennt/wieder da" mit der Dekoder-Verzögerung. Gibt es einen festen Ton-Versatz im Hintergrund, lässt er sich im Setup getrennt einstellen.

## Verbindungswächter und Pausenbild
- Hängt der Upload (länger als 10 s keine Daten): Warnton, Durchsage und Chat-Zeile; nach 20 s baut die App die Verbindung zu Twitch neu auf. Beim Wiederkommen gibt es eine kurze Meldung.
- Ist die Sendeleistung dauerhaft zu schwach (ca. 12 s Stau trotz niedrigster Bitrate), sendet die App ein Pausenbild mit 1 Bild/s und wenig Bitrate, der Kameraton läuft weiter. Alle 20 s (bei Misserfolg bis 120 s) wird geprüft, ob das Kamerabild wieder passt.
- Setup → Verbindungswächter: ein-/ausschalten, Text, Pausenbild von Hand senden (zum Testen).
