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

  /* ---------- Echte Audio-Dateien (mit synthetischem Ersatz, falls Laden fehlschlägt) ---------- */
  const buffers = {};
  const loading = {};
  const FILES = { fail: "assets/audio/fail.mp3", question: "assets/audio/question.mp3", win: "assets/audio/win.mp3", hohoho: "assets/audio/hohoho.mp3", intro: "assets/audio/intro.mp3" };

  function loadBuffer(name) {
    if (buffers[name] || loading[name] || !context || typeof fetch !== "function") return;
    loading[name] = true;
    fetch(FILES[name])
      .then(function (response) { if (!response.ok) throw new Error("HTTP " + response.status); return response.arrayBuffer(); })
      .then(function (data) {
        return new Promise(function (resolve, reject) { context.decodeAudioData(data, resolve, reject); });
      })
      .then(function (buffer) {
        buffers[name] = buffer;
        if (pendingOnce[name] !== undefined) { playBuffer(name, pendingOnce[name]); delete pendingOnce[name]; }
        if (musicWanted === name) playMusic();
      })
      .catch(function () { loading[name] = false; if (pendingOnce[name] !== undefined) { delete pendingOnce[name]; } });
  }

  function preload() {
    if (!ensureContext()) return;
    Object.keys(FILES).forEach(loadBuffer);
  }

  function playBuffer(name, volume) {
    if (!buffers[name] || !context || !master) return false;
    const source = context.createBufferSource();
    const gain = context.createGain();
    source.buffer = buffers[name];
    gain.gain.value = volume;
    source.connect(gain);
    gain.connect(master);
    source.start();
    return true;
  }

  /* Hintergrundmusik (eine Spur zugleich): "intro" auf dem Startbildschirm, "question" bei Fragen */
  let musicWanted = null;
  let musicName = null;
  let musicSource = null;
  let musicGain = null;
  const MUSIC_VOLUME = { intro: 0.55, question: 0.5 };

  function playMusic() {
    if (!musicWanted || musicName === musicWanted) return;
    if (!ensureContext()) return;
    if (!buffers[musicWanted]) { loadBuffer(musicWanted); return; }
    fadeOutMusic();
    musicName = musicWanted;
    musicSource = context.createBufferSource();
    musicGain = context.createGain();
    musicSource.buffer = buffers[musicName];
    musicSource.loop = true;
    musicGain.gain.setValueAtTime(0.0001, context.currentTime);
    musicGain.gain.exponentialRampToValueAtTime(MUSIC_VOLUME[musicName] || 0.5, context.currentTime + 1);
    musicSource.connect(musicGain);
    musicGain.connect(master);
    musicSource.start();
  }

  function fadeOutMusic() {
    if (!musicSource || !context) { musicSource = null; musicName = null; return; }
    const source = musicSource;
    const gain = musicGain;
    musicSource = null;
    musicGain = null;
    musicName = null;
    try {
      gain.gain.cancelScheduledValues(context.currentTime);
      gain.gain.setValueAtTime(Math.max(0.0002, gain.gain.value), context.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.0001, context.currentTime + 0.8);
      source.stop(context.currentTime + 0.9);
    } catch (error) { try { source.stop(); } catch (e) { /* egal */ } }
  }

  function startMusic(name) {
    musicWanted = name || "intro";
    playMusic();
  }

  function stopMusic() {
    musicWanted = null;
    fadeOutMusic();
  }

  /* Einmal-Effekte; solange die Datei noch lädt, wird sie nachgeholt */
  const pendingOnce = {};
  function playOnce(name, volume, fallback) {
    if (!ensureContext()) return;
    if (playBuffer(name, volume)) return;
    if (loading[name]) { pendingOnce[name] = volume; return; }
    fallback();
  }

  function win() { playOnce("win", 0.9, winSynth); }
  function winSynth() {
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

  function lose() { playOnce("fail", 0.9, loseSynth); }
  function loseSynth() {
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

  /* Tiefes, synthetisches „Ho-ho-ho": Sägezahn-Stimme durch zwei Formant-Filter (Vokal „o"),
     leichtes Vibrato und ein Hauch Rauschen für das „h". */
  function hohoho() { playOnce("hohoho", 1, hohohoSynth); }
  function hohohoSynth() {
    if (!ensureContext()) return;
    const base = context.currentTime + 0.02;
    const pitches = [132, 118, 100];
    pitches.forEach(function (f0, index) {
      const t = base + index * 0.5;
      const length = index === 2 ? 0.62 : 0.4;
      const source = context.createOscillator();
      source.type = "sawtooth";
      source.frequency.setValueAtTime(f0 * 1.12, t);
      source.frequency.exponentialRampToValueAtTime(f0 * 0.86, t + length);
      const vibrato = context.createOscillator();
      const vibratoGain = context.createGain();
      vibrato.frequency.value = 6;
      vibratoGain.gain.value = f0 * 0.025;
      vibrato.connect(vibratoGain);
      vibratoGain.connect(source.frequency);
      const f1 = context.createBiquadFilter();
      f1.type = "bandpass"; f1.frequency.value = 520; f1.Q.value = 5;
      const f2 = context.createBiquadFilter();
      f2.type = "bandpass"; f2.frequency.value = 940; f2.Q.value = 7;
      const mix = context.createGain();
      const envelope = context.createGain();
      envelope.gain.setValueAtTime(0.0001, t);
      envelope.gain.exponentialRampToValueAtTime(1, t + 0.07);
      envelope.gain.exponentialRampToValueAtTime(0.55, t + length * 0.6);
      envelope.gain.exponentialRampToValueAtTime(0.0001, t + length);
      source.connect(f1); source.connect(f2);
      f1.connect(mix); f2.connect(mix);
      mix.gain.value = 1.6;
      mix.connect(envelope); envelope.connect(master);
      source.start(t); vibrato.start(t);
      source.stop(t + length + 0.05); vibrato.stop(t + length + 0.05);
      // Hauch für das „h"
      const frames = Math.floor(context.sampleRate * 0.08);
      const buffer = context.createBuffer(1, frames, context.sampleRate);
      const data = buffer.getChannelData(0);
      for (let i = 0; i < frames; i += 1) data[i] = (Math.random() * 2 - 1) * (1 - i / frames);
      const noise = context.createBufferSource();
      noise.buffer = buffer;
      const noiseFilter = context.createBiquadFilter();
      noiseFilter.type = "bandpass"; noiseFilter.frequency.value = 1500; noiseFilter.Q.value = 0.8;
      const noiseGain = context.createGain();
      noiseGain.gain.value = 0.25;
      noise.connect(noiseFilter); noiseFilter.connect(noiseGain); noiseGain.connect(master);
      noise.start(t);
    });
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
    unlock: function () { const c = ensureContext(); if (c) { preload(); playMusic(); } return c; },
    startMusic: startMusic,
    stopMusic: stopMusic,
    preload: preload,
    win: win,
    lose: lose,
    tick: tick,
    reveal: reveal,
    hohoho: hohoho,
    setEnabled: setEnabled,
    toggle: toggle,
    isEnabled: function () { return enabled; }
  });
})(window);
