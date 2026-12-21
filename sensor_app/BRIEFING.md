# Briefing: Sensor-Assistent (Android)

Eine Handy-App, die alle verfügbaren Sensoren auswertet, darauf reagiert, mit Stimme antwortet, ein Gesicht hat und zuhören kann.

## Anforderungen

1. **Sensoren**: Bewegung/Neigung, Schütteln, Licht, Näherung, Luftdruck, Kompass, Ort/Geschwindigkeit, Berührung, Lautstärke. Alle verfügbaren Sensoren werden erkannt und genutzt, fehlende werden übersprungen.
2. **Reaktion**: Die App reagiert auf Sensorereignisse (z. B. Schütteln, Dunkelheit, Nähe) mit Gesichtsausdruck und einer KI-Antwort.
3. **Gesicht**: Ein animiertes Gesicht mit Augen und Mund, das Emotion und Sprechbewegung zeigt.
4. **Stimme**: KI-generierte Sprachausgabe vom XIAOZHI-kompatiblen Server. Android-System-TTS ist nicht die Ziel-Sprachausgabe.
5. **Zuhören**: Sprache wird erkannt und als Text an XIAOZHI übergeben. Die aktuelle Android-Version nutzt dafür Android SpeechRecognizer; serverseitige Opus-Streaming-ASR ist ein späterer Ausbauschritt.
6. **XIAOZHI**: WebSocket-Verbindung mit Protocol-Version 1, Geräte-/Client-ID, Session-Handshake, TTS-Audiostream (Opus) und MCP-Werkzeugen für Sensorstatus und Charakterwechsel.

## Architektur (verbindlich)

- **Gehirn und Stimme**: XIAOZHI-Server übernimmt LLM und neuronale TTS-Ausgabe.
- **Gehör**: SpeechRecognizer liefert den erkannten Text an XIAOZHI.
- **Audio**: XIAOZHI-Opus-Audio wird in der App dekodiert und über AudioTrack abgespielt.
- **Gesicht**: FaceEngine zeigt Emotion und Sprechbewegung.
- **Conversation Manager**: Sensor-Assistent ergänzt jede Anfrage um den aktuellen Sensorzustand und den gewählten Charakter.
- **MCP**: Die App bietet Werkzeuge für Sensorstatus und Charakterwechsel an.

## Kostenregel

Die App löst keine kostenpflichtigen API-Aufrufe eigenständig aus. Die Kosten bzw. Limits des konfigurierten XIAOZHI-Servers hängen von dessen Betreiber und Tarif ab. Ein kostenloser Server oder eigener Betrieb ist vorzuziehen.

## Anbieter-Vorgabe

- XIAOZHI-kompatible WebSocket-Adresse und Token werden in der App konfiguriert.
- Zugangsdaten werden nur in den Android-App-Einstellungen gespeichert, nie im Quellcode.
- Die bisherige Android-TTS-Implementierung ist durch XIAOZHI-Server-TTS ersetzt.

## Stand

Der Integrationszweig `sensor-ai-character` enthält den XIAOZHI-WebSocket-Client, Opus-Wiedergabe, Server-Konfiguration, Charakter-Prompting und erste MCP-Werkzeuge. Ein erfolgreicher CI-Build und ein Verbindungstest mit einem realen XIAOZHI-Server sind vor Freigabe erforderlich.
