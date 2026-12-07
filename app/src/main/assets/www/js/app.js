/* global ChristmasGame, ChristmasQuestions */
(function () {
  "use strict";

  const Game = window.ChristmasGame;
  const QUESTIONS = window.ChristmasQuestions.QUESTIONS;
  const Sounds = window.ChristmasSounds || null;
  const GAME_KEY = "weihnachtsabend.game.v1";
  const DRAFT_KEY = "weihnachtsabend.draft.v1";
  const DRAFT_VERSION = 1;
  const ACTION_LOCK_MS = 320;
  const NO_ANIM = new URLSearchParams(window.location.search).has("noanim");
  // ?tv=1: Anzeige-Modus für den Fernseher (spiegelt den Spielstand vom Handy).
  const TV_MODE = new URLSearchParams(window.location.search).has("tv");
  const Bridge = !TV_MODE && window.AndroidTV ? window.AndroidTV : null;
  const EMBEDDED_TV = TV_MODE && window.location.hostname === "appassets.androidplatform.net";
  let lastRemote = "";
  let tvPoll = null;
  let tvStatusTimer = null;
  const reduceMotion = window.matchMedia
    ? window.matchMedia("(prefers-reduced-motion: reduce)")
    : { matches: false };

  const el = {};
  let game = null;
  let draft = { version: DRAFT_VERSION, players: [] };
  let editingId = null;
  let actionLocked = false;
  let actionLockStep = null;
  let autoTimer = null;
  let toastTimer = null;
  let confirmResolve = null;
  let draftIdCounter = 0;
  let storageWarned = false;
  const revealKeys = { gift: null, player: null };
  const slotTokens = new WeakMap();
  const slotRuns = new WeakMap();

  function byId(id) {
    return document.getElementById(id);
  }

  function cacheElements() {
    [
      "topbar", "statGifts", "statPlayers", "btnRestart", "btnSound",
      "viewSetup", "viewGift", "viewPlayer", "viewQuestion", "viewCorrect",
      "viewWrong", "viewExhausted", "viewFinished",
      "addForm", "nameInput", "btnAdd", "formError", "btnCancelEdit",
      "playerList", "emptyPlayers", "playerCount", "giftCount", "btnStart",
      "giftNumber", "giftTotal", "btnDrawPlayer",
      "playerGift", "playerName", "btnShowQuestion",
      "qGift", "qPlayer", "questionEn", "questionLv", "questionScroll",
      "btnRevealAnswer", "answerToggleLabel", "answerPanel", "answerLv", "answerEn",
      "btnCorrect", "btnWrong",
      "confetti", "winnerName", "winnerGift", "btnNextGift", "btnNextGiftLabel",
      "loserName", "loserGift", "btnNextPlayer",
      "exhaustedTotal", "exhaustedGifts", "exhaustedPlayers", "btnEndGame", "btnRestartExhausted",
      "finishedTitle", "finishedSubline", "winnerList", "btnNewGame",
      "confirmDialog", "confirmTitle", "confirmText", "btnCancelRestart", "btnConfirmRestart",
      "toast", "snow", "screenFlash",
      "giftHero", "santaFailHero", "qmark", "btnTv", "btnTvSetup", "tvDialog", "tvTitle", "tvText", "tvUrl", "tvClients",
      "btnTvClose", "btnTvToggle", "btnTvCast", "tvCastState", "tvStart", "btnTvStart", "tvStatus"
    ].forEach(function (id) {
      el[id] = byId(id);
    });
  }

  /* ---------------- Speicher ---------------- */

  function readJson(key) {
    try {
      const raw = window.localStorage.getItem(key);
      return raw ? JSON.parse(raw) : null;
    } catch (error) {
      return null;
    }
  }

  function writeJson(key, value) {
    try {
      window.localStorage.setItem(key, JSON.stringify(value));
      return true;
    } catch (error) {
      if (!storageWarned) {
        storageWarned = true;
        showToast("Spēles gaitu šajā ierīcē nevar saglabāt.");
      }
      return false;
    }
  }

  function removeKey(key) {
    try {
      window.localStorage.removeItem(key);
    } catch (error) {
      /* localStorage kann in seltenen Browser-Einstellungen gesperrt sein. */
    }
  }

  function saveDraft() {
    writeJson(DRAFT_KEY, draft);
  }

  function saveGame() {
    if (game && !TV_MODE) writeJson(GAME_KEY, game);
  }

  function nextDraftId() {
    let id;
    do {
      draftIdCounter += 1;
      id = "d" + Date.now().toString(36) + "-" + draftIdCounter.toString(36);
    } while (draft.players.some(function (player) { return player.id === id; }));
    return id;
  }

  function cleanName(value) {
    return String(value == null ? "" : value).trim().replace(/\s+/g, " ").slice(0, 48);
  }

  function loadDraft() {
    const raw = readJson(DRAFT_KEY);
    const result = { version: DRAFT_VERSION, players: [] };
    if (!raw || !Array.isArray(raw.players)) return result;
    const seen = Object.create(null);
    raw.players.forEach(function (entry) {
      if (!entry || typeof entry.name !== "string") return;
      const name = cleanName(entry.name);
      if (!name) return;
      let id = typeof entry.id === "string" && entry.id ? entry.id : nextDraftId();
      if (seen[id]) id = nextDraftId();
      seen[id] = true;
      result.players.push({ id: id, name: name });
    });
    return result;
  }

  /* ---------------- Ansichten ---------------- */

  function showView(id) {
    applyView(id);
  }

  function applyView(id) {
    const views = [
      el.viewSetup, el.viewGift, el.viewPlayer, el.viewQuestion,
      el.viewCorrect, el.viewWrong, el.viewExhausted, el.viewFinished
    ];
    let target = null;
    views.forEach(function (view) {
      const active = view.id === id;
      view.hidden = !active;
      view.classList.toggle("is-active", active);
      if (active) target = view;
    });
    if (target) {
      target.setAttribute("tabindex", "-1");
      // Der Fokus auf die aktive Fläche hilft Screenreadern, ohne die
      // Bildschirmtastatur auf dem Smartphone zu öffnen.
      try { target.focus({ preventScroll: true }); } catch (error) { target.focus(); }
      target.scrollTop = 0;
    }
    if (window.FX && target) window.FX.onView(target.id, game);
    if (Sounds) {
      const quiet = !TV_MODE && tvPresenting();
      if (quiet) Sounds.stopMusic();
      else if (id === "viewSetup") Sounds.startMusic("intro");
      else if (id === "viewQuestion") Sounds.startMusic("question");
      else Sounds.stopMusic();
    }
    pushTv();
  }

  function bumpStat(node, value) {
    if (node.textContent === value) return;
    const had = node.textContent !== "" && node.textContent !== "0";
    node.textContent = value;
    if (!had || animationsOff()) return;
    node.classList.remove("bump");
    void node.offsetWidth;
    node.classList.add("bump");
  }

  function updateStats() {
    if (!game) return;
    const stats = Game.getStats(game);
    bumpStat(el.statGifts, String(stats.openGifts));
    bumpStat(el.statPlayers, String(stats.activePlayers));
  }

  function renderSetup() {
    el.playerCount.textContent = String(draft.players.length);
    el.giftCount.textContent = String(draft.players.length);
    el.btnStart.disabled = draft.players.length === 0;
    el.emptyPlayers.hidden = draft.players.length > 0;
    el.btnAdd.textContent = editingId ? "Saglabāt" : "Pievienot";
    el.btnCancelEdit.hidden = !editingId;

    el.playerList.replaceChildren();
    draft.players.forEach(function (player, index) {
      const li = document.createElement("li");
      li.className = "player-row" + (player.id === editingId ? " is-editing" : "");
      li.dataset.id = player.id;

      const number = document.createElement("span");
      number.className = "player-index";
      number.textContent = String(index + 1).padStart(2, "0");

      const name = document.createElement("span");
      name.className = "player-name-text";
      name.textContent = player.name;

      const edit = document.createElement("button");
      edit.type = "button";
      edit.className = "icon-action edit";
      edit.dataset.action = "edit";
      edit.setAttribute("aria-label", "Rediģēt vārdu: " + player.name);
      edit.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m4 20 4.4-1 10.8-10.8a2.1 2.1 0 0 0-3-3L5.4 16 4 20Z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/><path d="m14.7 6.7 3 3" fill="none" stroke="currentColor" stroke-width="1.7"/></svg>';

      const remove = document.createElement("button");
      remove.type = "button";
      remove.className = "icon-action delete";
      remove.dataset.action = "delete";
      remove.setAttribute("aria-label", "Noņemt vārdu: " + player.name);
      remove.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 7h14M9 7V5h6v2M8 10v8M12 10v8M16 10v8M7 7l1 13h8l1-13" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round"/></svg>';

      li.append(number, name, edit, remove);
      el.playerList.appendChild(li);
    });
  }

  function renderGame() {
    if (!game) {
      showSetup();
      return;
    }

    clearAutoTimer();
    el.topbar.hidden = false;
    updateStats();
    const stats = Game.getStats(game);

    switch (game.step) {
      case "gift": {
        el.giftTotal.textContent = String(stats.totalGifts);
        showView("viewGift");
        const giftKey = "gift:" + game.currentGift + ":" + game.updatedAt;
        if (revealKeys.gift === giftKey) {
          if (!el.giftNumber.classList.contains("is-rolling")) {
            if (el.giftNumber.dataset.value !== String(game.currentGift)) {
              setSlotStatic(el.giftNumber, String(game.currentGift));
            }
            setBlocked(el.btnDrawPlayer, false);
          }
        } else {
          revealKeys.gift = giftKey;
          animateGift();
        }
        break;
      }

      case "player": {
        const player = Game.getPlayer(game, game.currentPlayerId);
        const name = player ? player.name : "?";
        el.playerGift.textContent = String(game.currentGift);
        showView("viewPlayer");
        const playerKey = "player:" + game.currentPlayerId + ":" + game.updatedAt;
        if (revealKeys.player === playerKey) {
          if (!el.playerName.classList.contains("is-rolling")) {
            if (el.playerName.dataset.value !== name) {
              setSlotStatic(el.playerName, name);
            }
            setBlocked(el.btnShowQuestion, false);
          }
        } else {
          revealKeys.player = playerKey;
          animatePlayer(name);
        }
        break;
      }

      case "question": {
        const question = Game.getQuestion(game, QUESTIONS);
        if (!question) {
          showToast("Pašreizējais jautājums netika atrasts. Spēle tiek beigta.");
          Game.endGame(game);
          saveGame();
          renderGame();
          return;
        }
        const player = Game.getPlayer(game, game.currentPlayerId);
        const questionChanged = el.answerPanel.dataset.questionId !== game.currentQuestionId;
        el.qGift.textContent = String(game.currentGift);
        el.qPlayer.textContent = player ? player.name : "?";
        el.answerLv.textContent = question.answerLv || "–";
        el.answerEn.textContent = question.answerEn || "–";
        if (questionChanged) {
          el.answerPanel.dataset.questionId = game.currentQuestionId;
          hideAnswer();
        }
        el.btnCorrect.disabled = false;
        el.btnWrong.disabled = false;
        const activeView = document.querySelector(".view.is-active");
        const freshQuestion = !activeView || activeView.id !== "viewQuestion" || questionChanged;
        showView("viewQuestion");
        el.questionScroll.scrollTop = 0;
        if (freshQuestion && !animationsOff()) {
          playQmarkHero();
          const lvEnd = typeInto(el.questionLv, question.lv, 1250);
          typeInto(el.questionEn, question.en, lvEnd + 150);
        } else {
          el.questionLv.textContent = question.lv;
          el.questionEn.textContent = question.en;
        }
        break;
      }

      case "correct": {
        const outcome = game.lastOutcome;
        const player = outcome ? Game.getPlayer(game, outcome.playerId) : null;
        el.winnerName.textContent = player ? player.name : "?";
        el.winnerGift.textContent = "dāvanu Nr. " + (outcome ? outcome.gift : "–");
        el.btnNextGiftLabel.textContent = game.openGifts.length === 0
          ? "Skatīt rezultātu"
          : "Nākamā dāvana";
        showView("viewCorrect");
        playGiftHero(el.giftHero, "hop");
        buildConfetti();
        playEffect("win");
        triggerFlash(false);
        break;
      }

      case "wrong": {
        const outcome = game.lastOutcome;
        const player = outcome ? Game.getPlayer(game, outcome.playerId) : null;
        el.loserName.textContent = player ? player.name : "?";
        el.loserGift.textContent = "Dāvana Nr. " + (outcome ? outcome.gift : "–");
        showView("viewWrong");
        playGiftHero(el.santaFailHero, "shake");
        playEffect("lose");
        triggerFlash(true);
        shakeScreen();
        break;
      }

      case "exhausted": {
        el.exhaustedTotal.textContent = String(QUESTIONS.length);
        el.exhaustedGifts.textContent = String(stats.openGifts);
        el.exhaustedPlayers.textContent = String(stats.activePlayers);
        showView("viewExhausted");
        break;
      }

      case "finished": {
        const winners = Game.getWinnerList(game);
        const open = game.openGifts.length;
        const active = game.activePlayerIds.length;
        el.finishedTitle.textContent = open === 0
          ? "Priecīgus Ziemassvētkus!"
          : "Spēle beigusies.";
        el.finishedSubline.textContent = open === 0
          ? "Lūk, jūsu dāvanas!"
          : "Atlikušās dāvanas netika izdalītas.";

        el.winnerList.replaceChildren();
        if (winners.length === 0) {
          const empty = document.createElement("li");
          empty.className = "no-winners";
          empty.textContent = "Šajā kārtā vēl nav izdalīta neviena dāvana.";
          el.winnerList.appendChild(empty);
        } else {
          winners.slice().sort(function (a, b) { return a.gift - b.gift; }).forEach(function (winner) {
            const li = document.createElement("li");
            const gift = document.createElement("span");
            gift.className = "winner-gift-number";
            gift.textContent = "Nr. " + winner.gift;
            const name = document.createElement("span");
            name.className = "winner-list-name";
            name.textContent = winner.name;
            li.append(gift, name);
            el.winnerList.appendChild(li);
          });
        }
        el.winnerList.dataset.count = String(winners.length);

        showView("viewFinished");
        break;
      }

      default:
        showSetup();
    }
  }

  function showSetup() {
    clearAutoTimer();
    el.topbar.hidden = true;
    renderSetup();
    showView("viewSetup");
  }

  function showGame() {
    if (!game) {
      showSetup();
      return;
    }
    renderGame();
  }

  /* ---------------- Zufalls-Deko (ohne Spielzustand) ---------------- */

  function buildSnow() {
    if (!el.snow || reduceMotion.matches) return;
    const fragment = document.createDocumentFragment();
    for (let i = 0; i < 22; i += 1) {
      const flake = document.createElement("span");
      flake.style.setProperty("--x", (Math.random() * 100).toFixed(2) + "%");
      flake.style.setProperty("--size", (2 + Math.random() * 4).toFixed(1) + "px");
      flake.style.setProperty("--duration", (14 + Math.random() * 16).toFixed(1) + "s");
      flake.style.setProperty("--delay", (-Math.random() * 26).toFixed(1) + "s");
      flake.style.setProperty("--drift", (-35 + Math.random() * 70).toFixed(0) + "px");
      flake.style.setProperty("--opacity", (0.22 + Math.random() * 0.36).toFixed(2));
      fragment.appendChild(flake);
    }
    el.snow.replaceChildren(fragment);

    const ambient = el.snow.parentNode;
    if (ambient && !ambient.querySelector(".sparkles")) {
      const sparkles = document.createElement("div");
      sparkles.className = "sparkles";
      for (let i = 0; i < 16; i += 1) {
        const star = document.createElement("i");
        star.textContent = i % 3 === 0 ? "✦" : "✧";
        star.style.setProperty("--x", (Math.random() * 96).toFixed(1) + "%");
        star.style.setProperty("--y", (Math.random() * 92).toFixed(1) + "%");
        star.style.setProperty("--s", (9 + Math.random() * 15).toFixed(0) + "px");
        star.style.setProperty("--d", (3 + Math.random() * 4).toFixed(1) + "s");
        star.style.setProperty("--delay", (-Math.random() * 6).toFixed(1) + "s");
        sparkles.appendChild(star);
      }
      ambient.appendChild(sparkles);
    }
  }

  function buildConfetti() {
    if (!el.confetti) return;
    el.confetti.replaceChildren();
    if (reduceMotion.matches) return;
    const colors = ["#ffe3a3", "#e3b25a", "#fff7e8", "#45b98d", "#c54a54", "#a9c8b1"];
    const fragment = document.createDocumentFragment();
    for (let i = 0; i < 26; i += 1) {
      const piece = document.createElement("i");
      if (i % 8 === 0) {
        piece.className = "star";
        piece.textContent = "✦";
      }
      piece.style.setProperty("--x", (Math.random() * 100).toFixed(2) + "%");
      piece.style.setProperty("--w", (5 + Math.random() * 6).toFixed(0) + "px");
      piece.style.setProperty("--h", (9 + Math.random() * 10).toFixed(0) + "px");
      piece.style.setProperty("--drift", (-90 + Math.random() * 180).toFixed(0) + "px");
      piece.style.setProperty("--spin", (-420 + Math.random() * 840).toFixed(0) + "deg");
      piece.style.setProperty("--duration", (1.7 + Math.random() * 1.2).toFixed(2) + "s");
      piece.style.setProperty("--delay", (Math.random() * 0.35).toFixed(2) + "s");
      piece.style.setProperty("--color", colors[Math.floor(Math.random() * colors.length)]);
      fragment.appendChild(piece);
    }
    // Feuerwerk-Salven
    const burstColors = ["#ffe3a3", "#ff8f9c", "#7fe0b6", "#fff7e8", "#9cc8ff"];
    for (let b = 0; b < 4; b += 1) {
      const firework = document.createElement("div");
      firework.className = "firework";
      firework.style.setProperty("--x", (12 + Math.random() * 76).toFixed(0) + "%");
      firework.style.setProperty("--y", (10 + Math.random() * 38).toFixed(0) + "%");
      const color = burstColors[Math.floor(Math.random() * burstColors.length)];
      const baseDelay = b * 0.28;
      for (let p = 0; p < 12; p += 1) {
        const angle = (p / 12) * Math.PI * 2;
        const dist = 60 + Math.random() * 60;
        const spark = document.createElement("b");
        spark.style.setProperty("--dx", (Math.cos(angle) * dist).toFixed(0) + "px");
        spark.style.setProperty("--dy", (Math.sin(angle) * dist).toFixed(0) + "px");
        spark.style.setProperty("--c", color);
        spark.style.setProperty("--delay", baseDelay.toFixed(2) + "s");
        firework.appendChild(spark);
      }
      fragment.appendChild(firework);
    }
    // aufsteigende Geschenke und Kugeln (PNG)
    const sprites = ["gift-red", "gift-green", "gift-gold", "gift-blue", "bauble-red", "bauble-gold"];
    for (let g = 0; g < 6; g += 1) {
      const gift = document.createElement("img");
      gift.className = "gift-rise-img";
      gift.src = "assets/img/" + sprites[g % sprites.length] + ".png";
      gift.alt = "";
      gift.style.setProperty("--x", (4 + Math.random() * 86).toFixed(0) + "%");
      gift.style.setProperty("--s", (46 + Math.random() * 38).toFixed(0) + "px");
      gift.style.setProperty("--d", (2.8 + Math.random() * 1.4).toFixed(2) + "s");
      gift.style.setProperty("--delay", (Math.random() * 0.9).toFixed(2) + "s");
      fragment.appendChild(gift);
    }
    el.confetti.replaceChildren(fragment);
  }

  /* ---------------- Show-Effekte: Slot, Sound, Stempel ---------------- */

  function animationsOff() {
    return reduceMotion.matches || NO_ANIM;
  }

  function setBlocked(button, blocked) {
    if (!button) return;
    button.disabled = blocked;
    button.classList.toggle("is-busy", blocked);
  }

  function cancelSlot(element) {
    if (!element) return;
    slotTokens.set(element, (slotTokens.get(element) || 0) + 1);
    const run = slotRuns.get(element);
    if (run) {
      if (run.animation) {
        try { run.animation.cancel(); } catch (error) { /* ignorieren */ }
      }
      if (run.tickTimer) window.clearInterval(run.tickTimer);
      slotRuns.delete(element);
      if (run.fail) run.fail();
    }
    element.classList.remove("is-rolling");
  }

  function setSlotStatic(element, finalText) {
    cancelSlot(element);
    element.replaceChildren(document.createTextNode(finalText));
    element.dataset.value = finalText;
    element.setAttribute("aria-label", finalText);
    element.classList.remove("is-rolling", "is-landed");
  }

  function buildSlotReel(element, values, finalText, cycles) {
    const clean = [];
    values.forEach(function (value) {
      const text = String(value);
      if (text && clean.indexOf(text) < 0) clean.push(text);
    });
    if (clean.length === 0) clean.push(finalText);

    const sequence = [];
    // Vorlauf links, damit zu Beginn keine Lücke neben dem ersten Wert klafft.
    const lead = clean.slice(-3);
    lead.forEach(function (value) { sequence.push(value); });
    for (let cycle = 0; cycle < cycles; cycle += 1) {
      for (let index = 0; index < clean.length; index += 1) {
        sequence.push(clean[index]);
      }
    }
    const finalIndex = sequence.length;
    sequence.push(finalText);
    // Nachlaufwerte, damit rechts neben dem Treffer keine Lücke entsteht.
    for (let extra = 0; extra < 3; extra += 1) {
      sequence.push(clean[extra % clean.length]);
    }

    element.replaceChildren();
    const windowEl = document.createElement("span");
    windowEl.className = "slot-window";
    const reel = document.createElement("span");
    reel.className = "slot-reel";
    reel.setAttribute("aria-hidden", "true");
    sequence.forEach(function (value, index) {
      const item = document.createElement("span");
      item.className = "slot-item";
      item.textContent = value;
      if (index === finalIndex) item.classList.add("is-final");
      reel.appendChild(item);
    });
    windowEl.appendChild(reel);
    element.appendChild(windowEl);
    element.dataset.value = finalText;
    element.setAttribute("aria-label", finalText);
    return {
      reel: reel,
      windowEl: windowEl,
      finalItem: reel.children[finalIndex],
      firstItem: reel.children[lead.length],
      finalIndex: finalIndex
    };
  }

  /**
   * Echte Lostrommel: Alle möglichen Werte laufen als waagerechte Reihe durch
   * das Sichtfeld und bleiben erst am ausgewählten Wert stehen. Die Auswahl
   * selbst hat die Engine längst getroffen – hier wird nur die Anzeige
   * inszeniert. Bei reduzierter Bewegung oder ?noanim=1 erscheint das Ergebnis
   * sofort.
   */
  function runSlot(element, values, finalText) {
    cancelSlot(element);
    const token = (slotTokens.get(element) || 0) + 1;
    slotTokens.set(element, token);
    element.classList.remove("is-landed");

    if (animationsOff() || !Array.isArray(values) || values.length === 0) {
      setSlotStatic(element, finalText);
      return Promise.resolve(true);
    }

    const cycles = values.length > 1 ? Math.max(3, Math.ceil(36 / values.length)) : 3;
    const parts = buildSlotReel(element, values, finalText, cycles);
    element.classList.add("is-rolling");

    return new Promise(function (resolve) {
      let settled = false;
      const run = {
        animation: null,
        tickTimer: null,
        fail: function () { finish(false); }
      };

      function finish(result) {
        if (settled) return;
        settled = true;
        if (run.tickTimer) window.clearInterval(run.tickTimer);
        slotRuns.delete(element);
        resolve(result);
      }

      function settle() {
        if (slotTokens.get(element) !== token) {
          finish(false);
          return;
        }
        element.classList.remove("is-rolling");
        element.classList.add("is-landed");
        if (parts.finalItem) parts.finalItem.classList.add("is-final");
        if (Sounds) Sounds.reveal();
        finish(true);
      }

      slotRuns.set(element, run);
      if (Sounds) {
        run.tickTimer = window.setInterval(function () { Sounds.tick(); }, 115);
      }

      const windowWidth = parts.windowEl.offsetWidth || 1;
      const finalItem = parts.finalItem;
      const firstItem = parts.firstItem;
      const centerOf = function (item) {
        return item.offsetLeft + item.offsetWidth / 2;
      };
      const startX = windowWidth / 2 - centerOf(firstItem);
      const target = windowWidth / 2 - centerOf(finalItem);
      const duration = 3400;

      if (typeof parts.reel.animate === "function") {
        const animation = parts.reel.animate(
          [
            { transform: "translateX(" + startX + "px)" },
            { transform: "translateX(" + target + "px)" }
          ],
          {
            duration: duration,
            easing: "cubic-bezier(.08,.6,.12,1)",
            fill: "forwards"
          }
        );
        run.animation = animation;
        animation.onfinish = settle;
        animation.oncancel = function () { finish(false); };
      } else {
        parts.reel.style.transform = "translateX(" + startX + "px)";
        void parts.reel.offsetWidth;
        parts.reel.style.transition =
          "transform " + duration + "ms cubic-bezier(.08,.6,.12,1)";
        parts.reel.style.transform = "translateX(" + target + "px)";
        window.setTimeout(settle, duration + 20);
      }
    });
  }

  function animateGift() {
    if (!game) return;
    const finalNumber = game.currentGift;
    const values = game.openGifts.length
      ? game.openGifts.slice().sort(function (a, b) { return a - b; }).map(String)
      : [String(finalNumber)];
    setBlocked(el.btnDrawPlayer, true);
    runSlot(el.giftNumber, values, String(finalNumber)).then(function (completed) {
      if (completed) setBlocked(el.btnDrawPlayer, false);
    });
  }

  function animatePlayer(finalName) {
    if (!game) return;
    let candidateIds = game.activePlayerIds.filter(function (id) {
      return !game.failedForCurrentGift.includes(id);
    });
    if (candidateIds.length === 0) candidateIds = game.activePlayerIds.slice();
    const names = candidateIds.map(function (id) {
      const player = Game.getPlayer(game, id);
      return player ? player.name : "?";
    });
    setBlocked(el.btnShowQuestion, true);
    runSlot(el.playerName, names.length ? names : [finalName], finalName).then(function (completed) {
      if (completed) setBlocked(el.btnShowQuestion, false);
    });
  }

  function playEffect(kind) {
    if (!Sounds) return;
    if (kind === "win") Sounds.win();
    else if (kind === "lose") Sounds.lose();
  }

  function triggerFlash(bad) {
    if (!el.screenFlash || animationsOff()) return;
    el.screenFlash.classList.remove("is-active", "flash-bad");
    void el.screenFlash.offsetWidth;
    if (bad) el.screenFlash.classList.add("flash-bad");
    el.screenFlash.classList.add("is-active");
  }

  function shakeScreen() {
    if (animationsOff()) return;
    const shell = document.querySelector(".app-shell");
    if (!shell) return;
    shell.classList.remove("is-shaking");
    void shell.offsetWidth;
    shell.classList.add("is-shaking");
    window.setTimeout(function () {
      shell.classList.remove("is-shaking");
    }, 520);
  }

  function hideAnswer() {
    if (!el.answerPanel) return;
    el.answerPanel.hidden = true;
    el.btnRevealAnswer.setAttribute("aria-expanded", "false");
    el.answerToggleLabel.textContent = "Parādīt atbildi";
  }

  function toggleAnswer() {
    if (!el.answerPanel || !game || game.step !== "question") return;
    const willShow = el.answerPanel.hidden;
    el.answerPanel.hidden = !willShow;
    el.btnRevealAnswer.setAttribute("aria-expanded", willShow ? "true" : "false");
    el.answerToggleLabel.textContent = willShow
      ? "Paslēpt atbildi"
      : "Parādīt atbildi";
    if (willShow) {
      if (Sounds) Sounds.reveal();
      try {
        el.answerPanel.scrollIntoView({
          block: "nearest",
          behavior: animationsOff() ? "auto" : "smooth"
        });
      } catch (error) {
        el.answerPanel.scrollIntoView();
      }
    }
    pushTv();
  }

  function syncSoundButton() {
    if (!el.btnSound || !Sounds) return;
    const on = Sounds.isEnabled();
    el.btnSound.classList.toggle("is-muted", !on);
    el.btnSound.setAttribute("aria-pressed", on ? "true" : "false");
    el.btnSound.setAttribute("aria-label", on ? "Izslēgt skaņu" : "Ieslēgt skaņu");
  }

  function handleSoundToggle() {
    if (!Sounds) return;
    Sounds.toggle();
    syncSoundButton();
    if (Sounds.isEnabled()) Sounds.reveal();
  }

  /* Das Geschenk springt erst groß in der Bildmitte, hüpft und fliegt dann
     an seinen Platz über dem Text (FLIP-Animation, nur transform/opacity). */
  function playGiftHero(hero, mode) {
    if (!hero || animationsOff() || typeof hero.animate !== "function") return;
    try {
      const rect = hero.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      const zoom = TV_MODE
        ? (parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--tvz")) || 1)
        : 1;
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      const bigHeight = Math.min(vh * 0.6, (vw * 0.86) * (rect.height / rect.width));
      const k = bigHeight / rect.height;
      const dx = (vw / 2 - (rect.left + rect.width / 2)) / zoom;
      const dy = (vh / 2 - (rect.top + rect.height / 2)) / zoom;
      const hop = bigHeight / zoom;
      const at = function (up, sx, sy, rot) {
        return "translate(" + dx + "px," + (dy - up) + "px) rotate(" + (rot || 0) + "deg) scale(" + (k * sx) + "," + (k * sy) + ")";
      };
      const frames = mode === "shake" ? [
        { transform: at(0, 0.2, 0.2, -25), opacity: 0, offset: 0 },
        { transform: at(0, 1, 1, 0), opacity: 1, offset: 0.12, easing: "cubic-bezier(.2,1.3,.4,1)" },
        { transform: at(0, 1, 1, -7), offset: 0.2 },
        { transform: at(0, 1, 1, 6), offset: 0.27 },
        { transform: at(0, 1, 1, -5), offset: 0.34 },
        { transform: at(0, 1, 1, 4), offset: 0.41 },
        { transform: at(0, 1, 1, -2), offset: 0.48 },
        { transform: at(0, 1, 1, 0), offset: 0.54 },
        { transform: at(0, 1, 1, 0), offset: 0.68, easing: "cubic-bezier(.55,0,.2,1)" },
        { transform: "translate(0,0) rotate(0deg) scale(1,1)", opacity: 1, offset: 1 }
      ] : [
        { transform: at(0, 0.2, 0.2), opacity: 0, offset: 0 },
        { transform: at(0, 1, 1), opacity: 1, offset: 0.1, easing: "cubic-bezier(.2,1.4,.4,1)" },
        { transform: at(hop * 0.22, 0.97, 1.04), offset: 0.2, easing: "ease-out" },
        { transform: at(0, 1.06, 0.94), offset: 0.28, easing: "ease-in" },
        { transform: at(hop * 0.14, 0.98, 1.03), offset: 0.37, easing: "ease-out" },
        { transform: at(0, 1.04, 0.96), offset: 0.44, easing: "ease-in" },
        { transform: at(hop * 0.07, 0.99, 1.01), offset: 0.52, easing: "ease-out" },
        { transform: at(0, 1, 1), offset: 0.58 },
        { transform: at(0, 1, 1), offset: 0.68, easing: "cubic-bezier(.55,0,.2,1)" },
        { transform: "translate(0,0) scale(1,1)", opacity: 1, offset: 1 }
      ];
      hero.animate(frames, { duration: 2500, fill: "backwards" });
    } catch (error) { /* Animation ist Deko */ }
  }

  /* Fragezeichen: groß in der Mitte einblenden, dann an seinen Platz zoomen */
  function playQmarkHero() {
    const q = el.qmark;
    if (!q || animationsOff() || typeof q.animate !== "function") return;
    try {
      q.classList.remove("is-floating");
      const rect = q.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      const vw = window.innerWidth;
      const vh = window.innerHeight;
      const bigHeight = Math.min(vh * 0.72, (vw * 0.8) * (rect.height / rect.width));
      const k = bigHeight / rect.height;
      const dx = vw / 2 - (rect.left + rect.width / 2);
      const dy = vh / 2 - (rect.top + rect.height / 2);
      const at = function (sc, rot) {
        return "translate(" + dx + "px," + dy + "px) rotate(" + rot + "deg) scale(" + (k * sc) + ")";
      };
      const anim = q.animate([
        { transform: at(0.1, -35), opacity: 0, offset: 0 },
        { transform: at(1.04, 5), opacity: 1, offset: 0.2, easing: "ease-in-out" },
        { transform: at(1, -4), offset: 0.32, easing: "ease-in-out" },
        { transform: at(1, 3), offset: 0.44, easing: "ease-in-out" },
        { transform: at(1, 0), offset: 0.52, easing: "cubic-bezier(.55,0,.2,1)" },
        { transform: "translate(0,0) rotate(0deg) scale(1)", opacity: 1, offset: 1 }
      ], { duration: 1900, fill: "backwards" });
      anim.onfinish = function () { q.classList.add("is-floating"); };
    } catch (error) { /* Animation ist Deko */ }
  }

  /* Text Buchstabe für Buchstabe aufbauen; das Layout bleibt stabil, weil
     alle Zeichen von Anfang an da sind und nur eingeblendet werden. */
  function typeInto(node, text, delay) {
    node.replaceChildren();
    const frag = document.createDocumentFragment();
    const step = Math.max(14, Math.min(38, 1300 / Math.max(1, text.length)));
    let index = 0;
    text.split(" ").forEach(function (word, wi, all) {
      const wrap = document.createElement("span");
      wrap.className = "tw-word";
      Array.from(word).forEach(function (ch) {
        const span = document.createElement("span");
        span.className = "tw";
        span.textContent = ch;
        span.style.animationDelay = (delay + index * step) + "ms";
        index += 1;
        wrap.appendChild(span);
      });
      frag.appendChild(wrap);
      if (wi < all.length - 1) {
        frag.appendChild(document.createTextNode(" "));
        index += 1;
      }
    });
    node.appendChild(frag);
    node.setAttribute("aria-label", text);
    return delay + index * step;
  }

  /* ---------------- Timer und Sperren ---------------- */

  function clearAutoTimer() {
    if (autoTimer) {
      window.clearTimeout(autoTimer);
      autoTimer = null;
    }
  }

  function scheduleAuto(callback, delay) {
    clearAutoTimer();
    if (TV_MODE) return;
    if (el.confirmDialog && el.confirmDialog.open) return;
    if (el.tvDialog && el.tvDialog.open) return;
    autoTimer = window.setTimeout(function () {
      autoTimer = null;
      if (!actionLocked) callback();
    }, delay);
  }

  function resumeAutoForStep() {
    if (!game) return;
    // Nach Sieg oder Niederlage wird bewusst auf den Spieler gewartet (kein Auto-Weiter).
  }

  function runAction(expectedStep, action) {
    if (!game || game.step !== expectedStep) return;
    // Nur eine Wiederholung innerhalb desselben Schritts blocken. Sobald die
    // Engine weitergeschaltet hat, darf die nächste Aktion sofort folgen.
    if (actionLocked && actionLockStep === expectedStep) return;
    actionLocked = true;
    actionLockStep = expectedStep;
    try {
      action();
    } catch (error) {
      if (window.console && console.error) console.error(error);
      showToast(error && error.message ? error.message : "Kaut kas nogāja greizi.");
      if (game) renderGame();
    } finally {
      window.setTimeout(function () {
        actionLocked = false;
        actionLockStep = null;
      }, ACTION_LOCK_MS);
    }
  }

  /* ---------------- Aktionen ---------------- */

  function handleSetupSubmit(event) {
    event.preventDefault();
    const name = cleanName(el.nameInput.value);
    if (!name) {
      showFormError("Lūdzu, ievadi vārdu.");
      el.nameInput.focus();
      return;
    }

    if (editingId) {
      const player = draft.players.find(function (entry) { return entry.id === editingId; });
      if (player) player.name = name;
      editingId = null;
    } else {
      draft.players.push({ id: nextDraftId(), name: name });
    }
    el.nameInput.value = "";
    clearFormError();
    saveDraft();
    renderSetup();
    el.nameInput.focus();
  }

  function startEdit(id) {
    const player = draft.players.find(function (entry) { return entry.id === id; });
    if (!player) return;
    editingId = id;
    el.nameInput.value = player.name;
    clearFormError();
    renderSetup();
    el.nameInput.focus();
    el.nameInput.select();
  }

  function cancelEdit() {
    editingId = null;
    el.nameInput.value = "";
    clearFormError();
    renderSetup();
  }

  function deletePlayer(id) {
    if (editingId === id) cancelEdit();
    draft.players = draft.players.filter(function (player) { return player.id !== id; });
    saveDraft();
    renderSetup();
  }

  function showFormError(message) {
    el.formError.textContent = message;
    el.formError.hidden = false;
  }

  function clearFormError() {
    el.formError.textContent = "";
    el.formError.hidden = true;
  }

  function startGameFromSetup() {
    if (game) return;
    const names = draft.players.map(function (player) { return player.name; });
    if (names.length === 0) {
      showFormError("Pievieno vismaz vienu vārdu.");
      el.nameInput.focus();
      return;
    }
    try {
      game = Game.startGame(names);
      saveGame();
      editingId = null;
      el.nameInput.value = "";
      clearFormError();
    } catch (error) {
      showFormError(error && error.message ? error.message : "Spēli neizdevās sākt.");
      return;
    }
    renderGame();
  }

  function handleDrawPlayer() {
    runAction("gift", function () {
      Game.drawPlayer(game);
      saveGame();
      renderGame();
    });
  }

  function handleShowQuestion() {
    runAction("player", function () {
      Game.drawQuestion(game, QUESTIONS);
      saveGame();
      renderGame();
    });
  }

  function handleCorrect() {
    if (actionLocked || !game || game.step !== "question") return;
    el.btnCorrect.disabled = true;
    el.btnWrong.disabled = true;
    runAction("question", function () {
      Game.answerQuestion(game, true);
      saveGame();
      renderGame();
    });
  }

  function handleWrong() {
    if (actionLocked || !game || game.step !== "question") return;
    el.btnCorrect.disabled = true;
    el.btnWrong.disabled = true;
    runAction("question", function () {
      Game.answerQuestion(game, false);
      saveGame();
      renderGame();
    });
  }

  function handleNextGift() {
    runAction("correct", function () {
      clearAutoTimer();
      Game.continueAfterCorrect(game);
      saveGame();
      renderGame();
    });
  }

  function handleNextPlayer() {
    runAction("wrong", function () {
      clearAutoTimer();
      Game.continueAfterWrong(game);
      saveGame();
      renderGame();
    });
  }

  function handleEndGame() {
    runAction("exhausted", function () {
      Game.endGame(game);
      saveGame();
      renderGame();
    });
  }

  /* ---------------- Neustart mit Bestätigung ---------------- */

  function openConfirm(options) {
    if (confirmResolve) return Promise.resolve(false);
    if (!el.confirmDialog || typeof el.confirmDialog.showModal !== "function") {
      return Promise.resolve(window.confirm(options.title + "\n\n" + options.text));
    }
    clearAutoTimer();
    el.confirmTitle.textContent = options.title;
    el.confirmText.textContent = options.text;
    el.btnConfirmRestart.textContent = options.confirmLabel || "Sākt no jauna";
    el.btnCancelRestart.textContent = options.cancelLabel || "Turpināt spēli";
    try {
      el.confirmDialog.showModal();
    } catch (error) {
      return Promise.resolve(window.confirm(options.title + "\n\n" + options.text));
    }
    el.btnCancelRestart.focus();
    return new Promise(function (resolve) {
      confirmResolve = resolve;
    });
  }

  function settleConfirm(result) {
    if (!confirmResolve) {
      if (el.confirmDialog && el.confirmDialog.open) el.confirmDialog.close();
      return;
    }
    const resolve = confirmResolve;
    confirmResolve = null;
    if (el.confirmDialog.open) el.confirmDialog.close();
    resolve(Boolean(result));
    if (!result) resumeAutoForStep();
  }

  function requestRestart() {
    const finished = !game || game.step === "finished";
    openConfirm({
      title: finished ? "Jauna spēle?" : "Sākt no jauna?",
      text: finished
        ? "Rezultātu pārskats tiks aizvērts. Spēlētāju vārdi paliks nākamajai kārtai."
        : "Pašreizējā spēles gaita tiks dzēsta. Spēlētāju vārdi paliks, un tos var izmainīt pirms nākamā starta.",
      confirmLabel: "Sākt no jauna",
      cancelLabel: finished ? "Atpakaļ" : "Turpināt spēli"
    }).then(function (confirmed) {
      if (confirmed) resetToSetup();
    });
  }

  function resetToSetup() {
    clearAutoTimer();
    cancelSlot(el.giftNumber);
    cancelSlot(el.playerName);
    revealKeys.gift = null;
    revealKeys.player = null;
    if (el.answerPanel) {
      el.answerPanel.dataset.questionId = "";
      hideAnswer();
    }
    setBlocked(el.btnDrawPlayer, false);
    setBlocked(el.btnShowQuestion, false);
    const names = game
      ? game.players.map(function (player) { return player.name; })
      : draft.players.map(function (player) { return player.name; });

    game = null;
    removeKey(GAME_KEY);
    editingId = null;
    el.nameInput.value = "";
    clearFormError();
    draft = {
      version: DRAFT_VERSION,
      players: names.map(function (name) {
        return { id: nextDraftId(), name: name };
      })
    };
    saveDraft();
    el.topbar.hidden = true;
    renderSetup();
    showView("viewSetup");
  }

  /* ---------------- Toast ---------------- */

  function showToast(message) {
    if (!el.toast || TV_MODE) return;
    if (toastTimer) window.clearTimeout(toastTimer);
    el.toast.textContent = message;
    el.toast.hidden = false;
    window.requestAnimationFrame(function () {
      el.toast.classList.add("is-visible");
    });
    toastTimer = window.setTimeout(function () {
      el.toast.classList.remove("is-visible");
      toastTimer = window.setTimeout(function () {
        el.toast.hidden = true;
      }, 220);
    }, 2800);
  }

  /* ---------------- Ereignisse ---------------- */

  function bindEvents() {
    el.addForm.addEventListener("submit", handleSetupSubmit);
    el.nameInput.addEventListener("input", clearFormError);
    el.nameInput.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && editingId) {
        event.preventDefault();
        cancelEdit();
      }
    });
    el.btnCancelEdit.addEventListener("click", cancelEdit);

    el.playerList.addEventListener("click", function (event) {
      const button = event.target.closest("button[data-action]");
      if (!button) return;
      const row = button.closest(".player-row");
      if (!row) return;
      if (button.dataset.action === "edit") startEdit(row.dataset.id);
      else if (button.dataset.action === "delete") deletePlayer(row.dataset.id);
    });

    el.btnStart.addEventListener("click", startGameFromSetup);
    el.btnDrawPlayer.addEventListener("click", handleDrawPlayer);
    el.btnShowQuestion.addEventListener("click", handleShowQuestion);
    el.btnRevealAnswer.addEventListener("click", toggleAnswer);
    el.btnSound.addEventListener("click", handleSoundToggle);
    el.btnCorrect.addEventListener("click", handleCorrect);
    el.btnWrong.addEventListener("click", handleWrong);
    el.btnNextGift.addEventListener("click", handleNextGift);
    el.btnNextPlayer.addEventListener("click", handleNextPlayer);
    el.btnEndGame.addEventListener("click", handleEndGame);
    el.btnRestart.addEventListener("click", requestRestart);
    el.btnRestartExhausted.addEventListener("click", requestRestart);
    el.btnNewGame.addEventListener("click", requestRestart);

    el.btnCancelRestart.addEventListener("click", function () { settleConfirm(false); });
    el.btnConfirmRestart.addEventListener("click", function () { settleConfirm(true); });
    el.confirmDialog.addEventListener("cancel", function (event) {
      event.preventDefault();
      settleConfirm(false);
    });
    el.confirmDialog.addEventListener("close", function () {
      if (confirmResolve) {
        const resolve = confirmResolve;
        confirmResolve = null;
        resolve(false);
        resumeAutoForStep();
      }
    });

    window.addEventListener("beforeunload", function (event) {
      if (!TV_MODE && game && game.step !== "finished") {
        event.preventDefault();
        event.returnValue = "";
      }
    });

    // Browser erlauben Audio erst nach einer Nutzergeste. Der erste Tipp
    // entsperrt die Sound-Engine; danach spielen alle Effekte sofort.
    if (Sounds && Sounds.preload) Sounds.preload();
    window.addEventListener("pointerdown", function unlockAudio() {
      if (Sounds) Sounds.unlock();
    }, { passive: true });
  }

  /* ---------------- Start / Wiederherstellung ---------------- */

  function restoreGame() {
    const stored = readJson(GAME_KEY);
    if (!stored) return null;
    const restored = Game.validateState(stored, QUESTIONS);
    if (!restored) {
      removeKey(GAME_KEY);
      return null;
    }
    return restored;
  }

  function registerServiceWorker() {
    if (!("serviceWorker" in navigator)) return;
    if (location.protocol !== "http:" && location.protocol !== "https:") return;
    if (location.hostname === "appassets.androidplatform.net") return;
    if (TV_MODE) return;
    window.addEventListener("load", function () {
      navigator.serviceWorker.register("sw.js").catch(function () {
        /* Die App funktioniert auch ohne Service Worker vollständig offline. */
      });
    });
  }

  /* ---------------- Fernseher: Sender (Handy) ---------------- */

  function pushTv() {
    if (!Bridge) return;
    try {
      const answerOpen = !!(game && game.step === "question" &&
        el.answerPanel && !el.answerPanel.hidden);
      Bridge.push(JSON.stringify({ game: game, answerOpen: answerOpen }));
    } catch (error) { /* Übertragung ist optional */ }
  }

  function tvRunning() {
    try { return Bridge ? String(Bridge.status() || "") : ""; } catch (error) { return ""; }
  }

  function tvPresenting() {
    try { return !!(Bridge && Bridge.presenting && Bridge.presenting()); } catch (error) { return false; }
  }

  function refreshTvDialog() {
    if (!Bridge) return;
    const url = tvRunning();
    const running = url !== "";
    const presenting = tvPresenting();
    el.tvCastState.hidden = !presenting;
    el.tvCastState.textContent = "✓ Televizors savienots ar Miracast";
    el.tvUrl.hidden = !running;
    el.tvClients.hidden = !running;
    if (running) {
      el.tvUrl.textContent = url;
      let count = 0;
      try { count = Number(Bridge.clients()) || 0; } catch (error) { count = 0; }
      el.tvClients.textContent = count > 0
        ? "✓ Savienoti televizori: " + count
        : "Televizors vēl nav savienots …";
      el.tvText.textContent = "Atver šo adresi televizora pārlūkā (tas pats WLAN).";
    }
    el.btnTvToggle.textContent = running ? "Beigt adreses pārraidi" : "Sākt ar adresi";
    el.btnTvToggle.classList.toggle("btn-rose", running);
    el.btnTvToggle.classList.toggle("btn-gold", !running);
    [el.btnTv].forEach(function (button) {
      if (button) button.classList.toggle("is-live", running || presenting);
    });
  }

  function openTvDialog() {
    if (!Bridge || !el.tvDialog) return;
    clearAutoTimer();
    refreshTvDialog();
    if (typeof el.tvDialog.showModal === "function") el.tvDialog.showModal();
    else el.tvDialog.setAttribute("open", "");
    if (tvPoll) window.clearInterval(tvPoll);
    tvPoll = window.setInterval(refreshTvDialog, 1500);
  }

  function closeTvDialog() {
    if (el.tvDialog.open) el.tvDialog.close();
  }

  function toggleTv() {
    if (!Bridge) return;
    if (tvRunning() !== "") {
      try { Bridge.stop(); } catch (error) { /* ignorieren */ }
      el.tvText.textContent = "Izvēlies televizoru sistēmas sarakstā – spēle uz TV parādīsies automātiski.";
    } else {
      let result = "";
      try { result = String(Bridge.start() || ""); } catch (error) { result = "ERR"; }
      if (result.indexOf("ERR") === 0 || result === "") {
        el.tvText.textContent = "WLAN nav atrasts. Savieno tālruni ar WLAN un mēģini vēlreiz.";
      } else {
        pushTv();
      }
    }
    refreshTvDialog();
  }

  /* ---------------- Fernseher: Empfänger (?tv=1) ---------------- */

  function setTvStatus(text, fade) {
    if (!el.tvStatus) return;
    el.tvStatus.textContent = text;
    if (tvStatusTimer) window.clearTimeout(tvStatusTimer);
    if (fade) {
      tvStatusTimer = window.setTimeout(function () {
        el.tvStatus.textContent = "";
      }, 4000);
    }
  }

  function fitTv() {
    const zoom = Math.max(1, Math.min(3, window.innerHeight / 720));
    document.documentElement.style.setProperty("--tvz", zoom.toFixed(3));
  }

  function setRemoteAnswer(open) {
    if (!el.answerPanel || !game || game.step !== "question") return;
    const wasOpen = !el.answerPanel.hidden;
    el.answerPanel.hidden = !open;
    if (open && !wasOpen) {
      if (Sounds) Sounds.reveal();
      try {
        el.answerPanel.scrollIntoView({ block: "nearest", behavior: "smooth" });
      } catch (error) { el.answerPanel.scrollIntoView(); }
    }
  }

  function applyRemote(message) {
    const raw = JSON.stringify(message);
    if (raw === lastRemote) return;
    lastRemote = raw;
    const restored = message && message.game
      ? Game.validateState(message.game, QUESTIONS)
      : null;
    game = restored;
    if (!game) {
      cancelSlot(el.giftNumber);
      cancelSlot(el.playerName);
      revealKeys.gift = null;
      revealKeys.player = null;
      showSetup();
      return;
    }
    renderGame();
    setRemoteAnswer(!!message.answerOpen);
  }

  function connectTv() {
    if (typeof window.EventSource !== "function") {
      setTvStatus("Šis pārlūks neatbalsta pārraidi.", false);
      return;
    }
    const source = new EventSource("/events");
    source.onopen = function () { setTvStatus("Savienots ar tālruni", true); };
    source.onmessage = function (event) {
      try {
        applyRemote(JSON.parse(event.data));
        setTvStatus("Savienots ar tālruni", true);
      } catch (error) { /* ungültige Nachricht ignorieren */ }
    };
    source.onerror = function () {
      setTvStatus("Savienojums pārtrūcis – mēģina vēlreiz …", false);
    };
  }

  function startTvMode() {
    document.documentElement.classList.add("tv-mode");
    fitTv();
    window.addEventListener("resize", fitTv);
    // Eingebettet (Miracast-Zweitbildschirm): Zustand kommt direkt von der App.
    window.__tvReceive = function (json) {
      try { applyRemote(JSON.parse(json)); } catch (error) { /* ignorieren */ }
    };
    if (EMBEDDED_TV) {
      showSetup();
      return;
    }
    el.tvStart.hidden = false;
    el.btnTvStart.addEventListener("click", function () {
      if (Sounds) {
        Sounds.unlock();
        Sounds.reveal();
      }
      el.tvStart.hidden = true;
    });
    try { el.btnTvStart.focus(); } catch (error) { /* ignorieren */ }
    showSetup();
    connectTv();
  }

  function init() {
    cacheElements();
    draft = loadDraft();
    game = restoreGame();
    bindEvents();
    syncSoundButton();
    buildSnow();
    if (window.FX) window.FX.init();
    registerServiceWorker();

    if (TV_MODE) {
      game = null;
      startTvMode();
      return;
    }

    if (Bridge) {
      el.btnTv.hidden = false;
      el.btnTvSetup.hidden = false;
      el.btnTv.addEventListener("click", openTvDialog);
      el.btnTvSetup.addEventListener("click", openTvDialog);
      el.btnTvClose.addEventListener("click", closeTvDialog);
      el.btnTvToggle.addEventListener("click", toggleTv);
      el.btnTvCast.addEventListener("click", function () {
        try { Bridge.castSettings(); } catch (error) { /* ignorieren */ }
        el.tvText.textContent = "Sarakstā izvēlies televizoru un atgriezies lietotnē. Ja nekas neparādās: Iestatījumi → Savienotās ierīces → Ekrāna pārraide.";
      });
      el.tvDialog.addEventListener("close", function () {
        if (tvPoll) {
          window.clearInterval(tvPoll);
          tvPoll = null;
        }
        resumeAutoForStep();
      });
      refreshTvDialog();
    }

    if (game) {
      renderGame();
      showToast(game.step === "finished"
        ? "Pēdējais rezultāts atjaunots."
        : "Notiekošā spēle atjaunota.");
    } else {
      showSetup();
    }
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", init);
  } else {
    init();
  }
})();
