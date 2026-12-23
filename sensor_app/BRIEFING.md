# Briefing: Sensor-Assistent mit XIAOZHI

## Ziel
Eine Android-App, die Smartphone-Sensoren nutzt, ein animiertes Gesicht zeigt, Sprache versteht und mit einer konfigurierbaren XIAOZHI-kompatiblen KI-Stimme antwortet.

## Verbindlicher Sprachweg
- Mikrofonaufnahme über Android AudioRecord (16 kHz, mono, PCM16).
- Kodierung in rohe Opus-Pakete mit Concentus (Protokollversion 1, 60-ms-Frames).
- Übertragung als WebSocket-Binärframes an den XIAOZHI-Server.
- Der Server übernimmt ASR, LLM und neuronale TTS.
- Empfangene Opus-Binärframes werden dekodiert und über AudioTrack abgespielt.
- Android SpeechRecognizer und Android TextToSpeech sind nicht Teil des aktiven Sprachwegs.

## WebSocket-Protokoll
- Header: Protocol-Version, Device-Id, Client-Id und optional Authorization: Bearer <token>.
- Geräte-Hello: type=hello, version=1, transport=websocket, audio_params=opus/16000/mono/60ms.
- Server-Hello muss transport=websocket bestätigen; session_id wird übernommen, sofern geliefert.
- Sprachaufnahme: listen start (mode=auto), anschließend rohe Opus-Binärframes; beim Beenden listen stop.
- Servernachrichten: stt, llm, tts start/sentence_start/stop, alert und mcp.
- Verbindungs-Handshake läuft mit 10-Sekunden-Timeout.

## Sensoren und MCP
- Sensoren: Beschleunigung, Gyroskop, Licht, Nähe, Luftdruck, Magnetfeld, GPS/Standort und Mikrofonpegel.
- Lokale EmotionEngine reagiert auf Bewegungen, Berührungen und Umgebungsänderungen.
- MCP-Werkzeuge: sensor.get_state, assistant.get_persona und assistant.set_persona.
- Der Server kann den Sensorzustand und die gewählte Persönlichkeit über MCP abfragen und die Persönlichkeit ändern.
- Für tatsächlich freche/liebe/chaotische Antworten muss der System-Prompt des XIAOZHI-Servers die MCP-Werkzeuge und die Persona berücksichtigen. Der Android-Client kann den Prompt eines fremden Servers nicht eigenmächtig ändern.

## Offizielle XIAOZHI-Anbindung
- Die App fragt den offiziellen OTA-Endpunkt https://api.tenclass.net/xiaozhi/ota/ ab.
- Geräte- und Client-ID werden lokal stabil gespeichert; Android verwendet eine virtuelle Gerätekennung im MAC-Format, keine auslesbare Hardware-MAC-Adresse.
- Ein Aktivierungscode wird in der App angezeigt. Nach der Bindung im XIAOZHI-Konto prüft die App den Aktivierungsstatus und übernimmt die vom Dienst gelieferten WebSocket-Zugangsdaten.
- Die manuelle WebSocket-Konfiguration bleibt als Alternative für kompatible Server erhalten.
- Der OTA-Aufruf meldet Android als eigenes Board-Profil. Ob der offizielle Dienst dieses virtuelle Profil für jedes Konto freischaltet, muss mit einem echten Konto geprüft werden.

## Kosten
- Die App selbst löst keine kostenpflichtigen KI-API-Aufrufe aus. Kosten oder Limits hängen vom verwendeten XIAOZHI-Server ab.

## Freigabekriterien
1. Gradle Unit-Tests und Debug-APK-Build erfolgreich.
2. WebSocket-Hello wird bestätigt und bei Timeout sauber abgebrochen.
3. Mikrofon-Opus-Uplink und Opus-TTS-Downlink sind implementiert.
4. App pausiert Mikrofon während TTS und nimmt danach wieder auf.
5. MCP-Werkzeuge liefern aktuelle Sensor- und Persona-Daten.
6. Ein echter Verbindungstest benötigt eine erreichbare XIAOZHI-Server-URL und ggf. ein gültiges Token.

## Stand 22.12.2026

XIAOZHI und externe TTS sind entfernt. Die App nutzt die Android-Sprachausgabe (System oder Samsung), die Android-Spracherkennung und optional Groq/OpenRouter. Updates laufen über das Release `sensor-xiaozhi-clean-latest`.

Im Wasserwaagen-Modus spielt die App die 56 aufgenommenen Sprüche aus `assets/waage` statt TTS ab (Zuordnung und Modusregeln: `WAAGE_AUDIO.md`). Wo keine passende Aufnahme vorhanden ist – und im Normalmodus bei den Nur-RATED_R-Aufnahmen – greift sie weiter auf die TTS-Sprüche aus `sprueche.txt` zurück.
