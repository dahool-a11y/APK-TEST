# Briefing: Sensor-Assistent (Android)

Eine Handy-App, die alle verfügbaren Sensoren auswertet, darauf reagiert, mit Stimme antwortet, ein Gesicht hat und zuhören kann.

## Anforderungen

1. **Sensoren**: Bewegung/Neigung, Schütteln, Licht, Näherung, Luftdruck, Kompass, Ort/Geschwindigkeit, Berührung, Lautstärke. Alle verfügbaren Sensoren werden erkannt und genutzt, fehlende werden übersprungen.
2. **Reaktion**: Die App reagiert auf Sensorereignisse (z. B. Schütteln, Dunkelheit, Nähe) mit Gesichtsausdruck und Stimme.
3. **Gesicht**: Ein animiertes Gesicht mit Augen und Mund, das Emotion und Sprechbewegung zeigt.
4. **Stimme**: Die App spricht Antworten aus (Text-to-Speech).
5. **Zuhören**: Die App nimmt Sprache auf und wandelt sie in Text um (Speech-to-Text), der an die KI-Logik übergeben wird.

## Architektur (verbindlich, siehe V0.1)

- **Gehirn** (`AIProvider`): nur Textverarbeitung, Kontext, Persönlichkeit, strukturiertes Antwortobjekt. Kein Audio, keine Animation.
- **Stimme** (`VoiceProvider`): nur Audioerzeugung, unabhängig vom LLM.
- **Gesicht** (`FaceEngine`): zeigt Emotion und Mundanimation aus dem Antwortobjekt.
- **Gehör** (`SpeechInput`): Spracherkennung, liefert Text an das Gehirn.
- **Conversation Manager**: verbindet alles, LLM und TTS bleiben austauschbar.

## Kostenregel

Nur kostenlose Anbieter oder lokale Funktionen. Keine automatischen kostenpflichtigen API-Aufrufe.

## Anbieter-Vorgabe

- Alles kostenlos. Kostenlose Kontingente und Open-Source-Modelle sind erlaubt, auch chinesische Dienste (z. B. Qwen, CosyVoice, Edge-TTS).
- Alles läuft über das Internet. Keine kostenpflichtigen Aufrufe ohne Freigabe.
- API-Schlüssel werden nur in der Konfiguration gespeichert, nie im Code.

## Stand

V0.1 umfasst nur die Grundstrukturen. Konkrete Anbieter kommen später.
