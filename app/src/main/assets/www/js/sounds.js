/*
 * Kleine Sound-Engine ohne Audiodateien.
 *
 * Alle Klänge werden zur Laufzeit mit der Web-Audio-API erzeugt. Dadurch
 * bleibt die App vollständig offline und winzig. Auf Geräten ohne
 * Web-Audio-Unterstützung oder bei stummgeschaltetem Ton passiert einfach
 * nichts – die App funktioniert unverändert weiter.
 */
(function (root) {
  "use strict";

  const STORAGE_KEY = "weihnachtsabend.sound.v1";
  let context = null;
  let master = null;
  let enabled = readEnabled();

  function readEnabled() {
    try {
      const raw = root.localStorage.getItem(STORAGE_KEY);
      return raw === null ? true : raw === "1";
    } catch (error) {
      return true;
    }
  }

  function persist() {
    try {
      root.localStorage.setItem(STORAGE_KEY, enabled ? "1" : "0");
    } catch (error) {
      /* localStorage kann gesperrt sein; dann bleibt der Ton eben an. */
    }
  }

  function ensureContext() {
    if (!enabled) return null;
    if (!context) {
      const AudioContextClass = root.AudioContext || root.webkitAudioContext;
      if (!AudioContextClass) return null;
      try {
        context = new AudioContextClass();
        master = context.createGain();
        master.gain.value = 0.5;
        master.connect(context.destination);
      } catch (error) {
        context = null;
        return null;
      }
    }
    if (context.state === "suspended") {
      try { context.resume().catch(function () {}); } catch (error) { /* ignorieren */ }
    }
    return context;
  }

  function tone(frequency, startOffset, duration, type, volume, glideTo) {
    if (!context || !master) return;
    const start = context.currentTime + Math.max(0, startOffset || 0);
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    oscillator.type = type || "sine";
    oscillator.frequency.setValueAtTime(frequency, start);
    if (glideTo) {
      oscillator.frequency.exponentialRampToValueAtTime(glideTo, start + duration);
    }
    gain.gain.setValueAtTime(0.0001, start);
    gain.gain.exponentialRampToValueAtTime(Math.max(0.0002, volume), start + 0.015);
    gain.gain.exponentialRampToValueAtTime(0.0001, start + duration);
    oscillator.connect(gain);
    gain.connect(master);
    oscillator.start(start);
    oscillator.stop(start + duration + 0.05);
  }

  function win() {
    if (!ensureContext()) return;
    const notes = [523.25, 659.25, 783.99, 1046.5];
    notes.forEach(function (frequency, index) {
      tone(frequency, index * 0.1, 0.26, "triangle", 0.24);
      tone(frequency / 2, index * 0.1, 0.22, "sine", 0.08);
    });
    tone(1318.51, 0.42, 0.55, "sine", 0.13);
    tone(1046.5, 0.42, 0.55, "triangle", 0.1);
    tone(783.99, 0.42, 0.55, "triangle", 0.08);
  }

  function lose() {
    if (!ensureContext()) return;
    const notes = [311.13, 293.66, 277.18, 233.08];
    notes.forEach(function (frequency, index) {
      tone(frequency, index * 0.17, 0.3, "sawtooth", 0.09, frequency * 0.95);
    });
    tone(116.54, 0.68, 0.6, "square", 0.07, 98);
    tone(110, 0.68, 0.6, "sine", 0.06, 92);
  }

  function tick() {
    if (!ensureContext()) return;
    tone(1450, 0, 0.03, "square", 0.035);
    tone(2200, 0.012, 0.02, "sine", 0.02);
  }

  function reveal() {
    if (!ensureContext()) return;
    tone(880, 0, 0.09, "triangle", 0.11, 1320);
    tone(1320, 0.07, 0.2, "sine", 0.1);
  }

  function setEnabled(value) {
    enabled = Boolean(value);
    persist();
    if (!enabled && context) {
      try { context.suspend(); } catch (error) { /* ignorieren */ }
    }
    if (enabled) ensureContext();
  }

  function toggle() {
    setEnabled(!enabled);
    return enabled;
  }

  root.ChristmasSounds = Object.freeze({
    unlock: ensureContext,
    win: win,
    lose: lose,
    tick: tick,
    reveal: reveal,
    setEnabled: setEnabled,
    toggle: toggle,
    isEnabled: function () { return enabled; }
  });
})(window);
