/*
 * Spiellogik ohne Oberfläche.
 *
 * Die Engine ist bewusst frei von DOM-, Zeit- und Netzwerkzugriffen. Dadurch
 * lassen sich alle Regeln mit Node testen, während die Oberfläche denselben
 * Code im Browser nutzt. Jede Zustandsänderung wird genau einmal ausgeführt;
 * doppelte Klicks können deshalb keine Spieler oder Geschenke mehrfach entfernen.
 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) {
    module.exports = factory();
  } else {
    root.ChristmasGame = factory();
  }
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

  const VERSION = 1;
  const STEPS = Object.freeze([
    "setup",
    "gift",
    "player",
    "question",
    "correct",
    "wrong",
    "exhausted",
    "finished"
  ]);

  function GameError(code, message) {
    this.name = "GameError";
    this.code = code;
    this.message = message || code;
    if (Error.captureStackTrace) Error.captureStackTrace(this, GameError);
  }
  GameError.prototype = Object.create(Error.prototype);
  GameError.prototype.constructor = GameError;

  function nowIso() {
    return new Date().toISOString();
  }

  function defaultRandom() {
    if (typeof globalThis !== "undefined" && globalThis.crypto && globalThis.crypto.getRandomValues) {
      const values = new Uint32Array(1);
      globalThis.crypto.getRandomValues(values);
      return values[0] / 4294967296;
    }
    return Math.random();
  }

  function randomIndex(length, rng) {
    if (!length) return -1;
    let value = Number((rng || defaultRandom)());
    if (!Number.isFinite(value)) value = 0;
    // Schutz gegen fehlerhafte Test-/Fremd-RNGs, die 1 oder Werte außerhalb liefern.
    value = Math.min(0.9999999999999999, Math.max(0, value));
    return Math.floor(value * length);
  }

  function pick(list, rng) {
    return list[randomIndex(list.length, rng)];
  }

  function uniqueIds(list) {
    const seen = Object.create(null);
    return list.every(function (id) {
      if (seen[id]) return false;
      seen[id] = true;
      return true;
    });
  }

  function sameIds(a, b) {
    if (a.length !== b.length) return false;
    const set = new Set(a);
    return b.every(function (id) { return set.has(id); });
  }

  function touch(state) {
    state.updatedAt = nowIso();
    return state;
  }

  function startGame(names, options) {
    options = options || {};
    const rng = options.rng || defaultRandom;
    const cleanNames = (Array.isArray(names) ? names : [])
      .map(function (name) { return String(name == null ? "" : name).trim(); })
      .filter(function (name) { return name.length > 0; });

    if (cleanNames.length === 0) {
      throw new GameError("NO_PLAYERS", "Mindestens ein Spielername wird benötigt.");
    }

    const players = cleanNames.map(function (name, index) {
      return { id: "p" + (index + 1), name: name };
    });
    const giftNumbers = players.map(function (_, index) { return index + 1; });
    const state = {
      version: VERSION,
      createdAt: nowIso(),
      updatedAt: nowIso(),
      step: "gift",
      players: players,
      activePlayerIds: players.map(function (player) { return player.id; }),
      openGifts: giftNumbers.slice(),
      currentGift: pick(giftNumbers, rng),
      currentPlayerId: null,
      currentQuestionId: null,
      usedQuestionIds: [],
      failedForCurrentGift: [],
      candidateReset: false,
      lastOutcome: null,
      history: []
    };
    return touch(state);
  }

  function getPlayer(state, playerId) {
    return state.players.find(function (player) { return player.id === playerId; }) || null;
  }

  function assertStep(state, expected) {
    if (!state || STEPS.indexOf(state.step) < 0) {
      throw new GameError("BAD_STATE", "Ungültiger Spielzustand.");
    }
    if (state.step !== expected) {
      throw new GameError(
        "WRONG_STEP",
        "Diese Aktion ist im Schritt \"" + state.step + "\" nicht erlaubt."
      );
    }
  }

  /**
   * Zieht nach Bestätigung der Geschenkenummer einen aktiven Spieler.
   * Bereits in dieser Runde für dasselbe Geschenk gescheiterte Spieler werden
   * ausgeschlossen. Waren alle aktiven Spieler erfolglos, wird die Liste
   * zurückgesetzt – so kann die Runde nie in einer Sackgasse enden.
   */
  function drawPlayer(state, options) {
    assertStep(state, "gift");
    const rng = (options && options.rng) || defaultRandom;
    if (!state.openGifts.includes(state.currentGift)) {
      throw new GameError("GIFT_NOT_OPEN", "Das aktuelle Geschenk ist nicht mehr offen.");
    }
    let candidates = state.activePlayerIds.filter(function (id) {
      return !state.failedForCurrentGift.includes(id);
    });
    let reset = false;
    if (candidates.length === 0) {
      state.failedForCurrentGift = [];
      candidates = state.activePlayerIds.slice();
      reset = true;
    }
    if (candidates.length === 0) {
      throw new GameError("NO_ACTIVE_PLAYERS", "Es sind keine aktiven Spieler mehr verfügbar.");
    }
    state.currentPlayerId = pick(candidates, rng);
    state.currentQuestionId = null;
    state.candidateReset = reset;
    state.lastOutcome = null;
    state.step = "player";
    return touch(state);
  }

  /**
   * Zieht eine noch nicht verwendete Frage. Ist der Pool erschöpft, wird
   * ausdrücklich in den Schritt "exhausted" gewechselt und niemals eine Frage
   * stillschweigend wiederholt.
   */
  function drawQuestion(state, questionPool, options) {
    assertStep(state, "player");
    const rng = (options && options.rng) || defaultRandom;
    if (!Array.isArray(questionPool) || questionPool.length === 0) {
      throw new GameError("NO_QUESTIONS", "Der Fragenpool ist leer.");
    }
    const unused = questionPool.filter(function (question) {
      return !state.usedQuestionIds.includes(question.id);
    });
    if (unused.length === 0) {
      state.currentQuestionId = null;
      state.step = "exhausted";
      return touch(state);
    }
    const question = pick(unused, rng);
    if (!question || typeof question.id !== "string") {
      throw new GameError("BAD_QUESTION", "Die gezogene Frage ist ungültig.");
    }
    state.currentQuestionId = question.id;
    state.step = "question";
    return touch(state);
  }

  /**
   * Einziger Ort, an dem eine Antwort ausgewertet wird. Die Frage wird in
   * beiden Fällen sofort als verwendet markiert. Die Methode prüft den Schritt,
   * damit ein zweiter Aufruf für dieselbe Frage wirkungslos scheitert.
   */
  function answerQuestion(state, correct) {
    assertStep(state, "question");
    if (!state.currentQuestionId) {
      throw new GameError("NO_CURRENT_QUESTION", "Es ist keine Frage ausgewählt.");
    }
    if (state.usedQuestionIds.includes(state.currentQuestionId)) {
      throw new GameError("QUESTION_ALREADY_USED", "Diese Frage wurde bereits beantwortet.");
    }
    if (!state.activePlayerIds.includes(state.currentPlayerId)) {
      throw new GameError("PLAYER_NOT_ACTIVE", "Der ausgewählte Spieler ist nicht mehr aktiv.");
    }

    const outcome = {
      correct: Boolean(correct),
      playerId: state.currentPlayerId,
      gift: state.currentGift,
      questionId: state.currentQuestionId
    };
    state.usedQuestionIds.push(state.currentQuestionId);
    state.history.push({
      playerId: outcome.playerId,
      gift: outcome.gift,
      questionId: outcome.questionId,
      correct: outcome.correct
    });
    state.lastOutcome = outcome;

    if (outcome.correct) {
      state.activePlayerIds = state.activePlayerIds.filter(function (id) {
        return id !== outcome.playerId;
      });
      state.openGifts = state.openGifts.filter(function (gift) {
        return gift !== outcome.gift;
      });
      state.failedForCurrentGift = [];
      state.candidateReset = false;
      state.step = "correct";
    } else {
      if (!state.failedForCurrentGift.includes(outcome.playerId)) {
        state.failedForCurrentGift.push(outcome.playerId);
      }
      state.step = "wrong";
    }
    return touch(state);
  }

  /**
   * Nach der Gewinneransicht: nächste offene Geschenkenummer ziehen oder das
   * Spiel beenden, wenn keine Geschenke mehr übrig sind.
   */
  function continueAfterCorrect(state, options) {
    assertStep(state, "correct");
    const rng = (options && options.rng) || defaultRandom;
    if (state.openGifts.length === 0 || state.activePlayerIds.length === 0) {
      state.step = "finished";
      state.currentGift = null;
      state.currentPlayerId = null;
      state.currentQuestionId = null;
      state.failedForCurrentGift = [];
      state.candidateReset = false;
      state.lastOutcome = null;
      return touch(state);
    }
    const nextGift = pick(state.openGifts, rng);
    state.currentGift = nextGift;
    state.currentPlayerId = null;
    state.currentQuestionId = null;
    state.failedForCurrentGift = [];
    state.candidateReset = false;
    state.lastOutcome = null;
    state.step = "gift";
    return touch(state);
  }

  /**
   * Nach der Verliereransicht: gleiches Geschenk, aber ein anderer noch nicht
   * gescheiterter Spieler. Sind alle aktiven Spieler durch, beginnt für dieses
   * Geschenk ein neuer Durchgang.
   */
  function continueAfterWrong(state, options) {
    assertStep(state, "wrong");
    const rng = (options && options.rng) || defaultRandom;
    if (state.activePlayerIds.length === 0) {
      state.step = "finished";
      state.currentGift = null;
      state.currentPlayerId = null;
      state.currentQuestionId = null;
      state.failedForCurrentGift = [];
      state.candidateReset = false;
      state.lastOutcome = null;
      return touch(state);
    }

    let candidates = state.activePlayerIds.filter(function (id) {
      return !state.failedForCurrentGift.includes(id);
    });
    let reset = false;
    if (candidates.length === 0) {
      state.failedForCurrentGift = [];
      candidates = state.activePlayerIds.slice();
      reset = true;
    }

    state.currentPlayerId = pick(candidates, rng);
    state.currentQuestionId = null;
    state.candidateReset = reset;
    state.lastOutcome = null;
    state.step = "player";
    return touch(state);
  }

  /**
   * Beendet ein laufendes Spiel (z. B. wenn der Fragenpool erschöpft ist).
   * Die bereits vergebenen Geschenke bleiben in der Historie erhalten.
   */
  function endGame(state) {
    if (state.step === "finished") return state;
    if (state.step === "setup") {
      throw new GameError("NOT_RUNNING", "Es läuft noch kein Spiel.");
    }
    state.step = "finished";
    state.currentGift = null;
    state.currentPlayerId = null;
    state.currentQuestionId = null;
    state.failedForCurrentGift = [];
    state.candidateReset = false;
    state.lastOutcome = null;
    return touch(state);
  }

  function getQuestion(state, questionPool) {
    if (!state.currentQuestionId) return null;
    return questionPool.find(function (question) {
      return question.id === state.currentQuestionId;
    }) || null;
  }

  function getStats(state) {
    const totalPlayers = state.players.length;
    const activePlayers = state.activePlayerIds.length;
    const openGifts = state.openGifts.length;
    return {
      totalPlayers: totalPlayers,
      activePlayers: activePlayers,
      wonGifts: totalPlayers - activePlayers,
      totalGifts: totalPlayers,
      openGifts: openGifts,
      givenGifts: totalPlayers - openGifts,
      usedQuestions: state.usedQuestionIds.length
    };
  }

  /**
   * Prüft einen aus localStorage wiederhergestellten Zustand. Fehlerhafte oder
   * unvollständige Daten werden verworfen, statt ein inkonsistentes Spiel
   * weiterzuführen. Die Prüfung ist bewusst streng, weil ein beschädigter
   * Spielstand sonst doppelte Geschenke oder Geister-Spieler erzeugen könnte.
   */
  function validateState(raw, questionPool) {
    if (!raw || typeof raw !== "object") return null;
    if (raw.version !== VERSION) return null;
    if (STEPS.indexOf(raw.step) < 0 || raw.step === "setup") return null;
    if (!Array.isArray(raw.players) || raw.players.length === 0) return null;
    if (!raw.players.every(function (player) {
      return player && typeof player.id === "string" && player.id.length > 0 &&
        typeof player.name === "string" && player.name.trim().length > 0;
    })) return null;
    if (!uniqueIds(raw.players.map(function (player) { return player.id; }))) return null;

    const playerIds = new Set(raw.players.map(function (player) { return player.id; }));
    const total = raw.players.length;
    if (!Array.isArray(raw.activePlayerIds) ||
        !raw.activePlayerIds.every(function (id) { return playerIds.has(id); }) ||
        !uniqueIds(raw.activePlayerIds)) return null;
    if (!Array.isArray(raw.openGifts) ||
        !raw.openGifts.every(function (gift) {
          return Number.isInteger(gift) && gift >= 1 && gift <= total;
        }) ||
        !uniqueIds(raw.openGifts)) return null;
    if (raw.activePlayerIds.length !== raw.openGifts.length) return null;
    if (!Array.isArray(raw.usedQuestionIds) || !uniqueIds(raw.usedQuestionIds)) return null;
    if (!Array.isArray(raw.failedForCurrentGift) ||
        !raw.failedForCurrentGift.every(function (id) {
          return raw.activePlayerIds.includes(id);
        }) ||
        !uniqueIds(raw.failedForCurrentGift)) return null;
    if (!Array.isArray(raw.history)) return null;

    if (raw.currentPlayerId != null && !playerIds.has(raw.currentPlayerId)) return null;
    if (raw.currentGift != null &&
        (!Number.isInteger(raw.currentGift) || raw.currentGift < 1 || raw.currentGift > total)) {
      return null;
    }
    if (raw.currentQuestionId != null && typeof raw.currentQuestionId !== "string") return null;

    if (raw.step === "gift" || raw.step === "player" || raw.step === "question") {
      if (!raw.openGifts.includes(raw.currentGift)) return null;
    }
    if (raw.step === "player" || raw.step === "question") {
      if (!raw.activePlayerIds.includes(raw.currentPlayerId)) return null;
    }
    if (raw.step === "question") {
      if (!raw.currentQuestionId) return null;
      if (raw.usedQuestionIds.includes(raw.currentQuestionId)) return null;
      if (Array.isArray(questionPool) && questionPool.length &&
          !questionPool.some(function (q) { return q.id === raw.currentQuestionId; })) {
        return null;
      }
    }
    if (raw.step === "correct" || raw.step === "wrong") {
      if (!raw.lastOutcome || typeof raw.lastOutcome !== "object") return null;
      if (!playerIds.has(raw.lastOutcome.playerId)) return null;
      if (!Number.isInteger(raw.lastOutcome.gift) || raw.lastOutcome.gift < 1 ||
          raw.lastOutcome.gift > total) return null;
    }

    // Ein normalisierter Klon verhindert, dass fremde Objektfelder im UI landen.
    return JSON.parse(JSON.stringify(raw));
  }

  function getWinnerList(state) {
    return state.history
      .filter(function (entry) { return entry.correct; })
      .map(function (entry) {
        const player = getPlayer(state, entry.playerId);
        return {
          playerId: entry.playerId,
          name: player ? player.name : "?",
          gift: entry.gift
        };
      })
      .sort(function (a, b) { return a.gift - b.gift; });
  }

  return Object.freeze({
    VERSION: VERSION,
    STEPS: STEPS,
    GameError: GameError,
    startGame: startGame,
    drawPlayer: drawPlayer,
    drawQuestion: drawQuestion,
    answerQuestion: answerQuestion,
    continueAfterCorrect: continueAfterCorrect,
    continueAfterWrong: continueAfterWrong,
    endGame: endGame,
    getPlayer: getPlayer,
    getQuestion: getQuestion,
    getStats: getStats,
    getWinnerList: getWinnerList,
    validateState: validateState,
    randomIndex: randomIndex,
    sameIds: sameIds
  });
});
