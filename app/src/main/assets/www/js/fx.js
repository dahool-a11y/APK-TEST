/*
 * Weihnachts-Effekte: Lichterkette, wachsender Schneehaufen und
 * Überraschungs-Animationen (Schlitten, Sternschnuppe, Kugelregen,
 * Schneeböe, Polarlicht). Reine Deko – kennt den Spielstand nur lesend.
 */
(function () {
  "use strict";

  const IMG = "assets/img/";
  const params = new URLSearchParams(window.location.search);
  const reduce = (window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches) ||
    params.has("noanim");
  const t0 = Date.now();
  let layer = null;
  let drift = null;
  let snow = null;
  let extraFlakes = [];
  let timer = null;
  let started = false;
  let lastEventAt = 0;
  let currentView = "";
  const BAUBLES = ["bauble-red", "bauble-gold", "bauble-green", "bauble-blue"];
  const GIFTS = ["gift-red", "gift-green", "gift-gold", "gift-blue"];

  function rand(min, max) { return min + Math.random() * (max - min); }
  function pick(list) { return list[Math.floor(Math.random() * list.length)]; }

  function make(tag, cls, parent) {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (parent) parent.appendChild(node);
    return node;
  }

  function image(name, cls, parent) {
    const img = make("img", cls, parent);
    img.src = IMG + name + ".png";
    img.alt = "";
    img.decoding = "async";
    return img;
  }

  function later(node, ms) {
    window.setTimeout(function () {
      if (node.parentNode) node.parentNode.removeChild(node);
    }, ms);
  }

  /* ---------------- Lichterkette ---------------- */

  function buildGarland() {
    const host = document.getElementById("garland");
    if (!host) return;
    host.replaceChildren();
    const width = window.innerWidth;
    const segments = Math.max(4, Math.round(width / 150));
    const bulbsPer = 3;
    const sag = 8;
    let path = "M0 4";
    const segW = 1000 / segments;
    for (let s = 0; s < segments; s += 1) {
      path += " Q" + (s * segW + segW / 2).toFixed(1) + " " + (4 + 2 * sag) + " " + ((s + 1) * segW).toFixed(1) + " 4";
    }
    host.innerHTML = '<svg viewBox="0 0 1000 34" preserveAspectRatio="none"><path d="' + path + '"/></svg>';
    const colors = ["#ff4d5e", "#ffd35a", "#5ee6a0", "#69b8ff", "#ff9ad0"];
    let k = 0;
    for (let s = 0; s < segments; s += 1) {
      for (let b = 1; b <= bulbsPer; b += 1) {
        const t = b / (bulbsPer + 1);
        const bulb = make("i", "", host);
        bulb.style.left = (((s + t) / segments) * 100).toFixed(3) + "%";
        bulb.style.top = (4 + 4 * sag * t * (1 - t) + 1).toFixed(1) + "px";
        const color = colors[k % colors.length];
        bulb.style.setProperty("--c", color);
        bulb.style.setProperty("--d", ((k % 7) * 0.37).toFixed(2) + "s");
        k += 1;
      }
    }
  }

  /* ---------------- Schnee ---------------- */

  function buildExtraFlakes() {
    snow = document.getElementById("snow");
    if (!snow || reduce) return;
    for (let i = 0; i < 26; i += 1) {
      const flake = document.createElement("span");
      flake.style.setProperty("--x", (Math.random() * 100).toFixed(2) + "%");
      flake.style.setProperty("--size", (2.5 + Math.random() * 4.5).toFixed(1) + "px");
      flake.style.setProperty("--duration", (12 + Math.random() * 14).toFixed(1) + "s");
      flake.style.setProperty("--delay", (-Math.random() * 24).toFixed(1) + "s");
      flake.style.setProperty("--drift", (-40 + Math.random() * 80).toFixed(0) + "px");
      flake.style.setProperty("--opacity", (0.25 + Math.random() * 0.4).toFixed(2));
      flake.hidden = true;
      snow.appendChild(flake);
      extraFlakes.push(flake);
    }
  }

  function levelFor(game) {
    const minutes = (Date.now() - t0) / 60000;
    const byTime = Math.min(0.3, (minutes / 25) * 0.3);
    let progress = 0;
    if (game && game.players && game.players.length) {
      const total = game.players.length;
      const given = total - (game.openGifts ? game.openGifts.length : total);
      progress = Math.max(0, Math.min(1, given / total));
    }
    return Math.min(1, 0.12 + byTime + progress * 0.58);
  }

  function setLevel(level) {
    if (drift) drift.style.setProperty("--lvl", level.toFixed(3));
    const visible = Math.round(extraFlakes.length * Math.max(0, Math.min(1, (level - 0.1) / 0.8)));
    extraFlakes.forEach(function (flake, index) { flake.hidden = index >= visible; });
  }

  /* ---------------- Überraschungs-Effekte ---------------- */

  function sleigh() {
    // Schlitten fliegt in der Hintergrund-Ebene, also hinter allen Karten und Texten
    const sky = document.querySelector(".ambient") || layer;
    const wrap = make("div", "fx-sleigh", sky);
    const width = Math.max(200, Math.min(window.innerWidth * 0.4, 440));
    wrap.style.setProperty("--w", width + "px");
    wrap.style.setProperty("--y", rand(9, 26).toFixed(0) + "vh");
    image("sleigh", "", wrap);
    const travel = window.innerWidth + width * 1.4;
    const duration = 7500 + width * 4;
    const rise = rand(-60, -20);
    wrap.animate([
      { transform: "translate(" + (-width * 1.1) + "px, 20px) rotate(4deg)" },
      { transform: "translate(" + (travel * 0.3 - width * 1.1) + "px, " + rise + "px) rotate(-3deg)", offset: .3 },
      { transform: "translate(" + (travel * 0.65 - width * 1.1) + "px, 10px) rotate(3deg)", offset: .65 },
      { transform: "translate(" + (travel - width * 1.1) + "px, " + rise + "px) rotate(-4deg)" }
    ], { duration: duration, easing: "linear", fill: "both" });
    later(wrap, duration + 200);
    // Ho-ho-ho, sobald der Schlitten ins Bild kommt (nicht doppelt, wenn das Handy auf den TV überträgt)
    window.setTimeout(function () {
      let casting = false;
      try { casting = !!(window.AndroidTV && window.AndroidTV.presenting && window.AndroidTV.presenting()); } catch (e) { /* egal */ }
      if (!casting && window.ChristmasSounds && window.ChristmasSounds.hohoho) window.ChristmasSounds.hohoho();
    }, 800);
    // Goldstaub: fällt hinter den Kufen aus dem Schlitten
    const started = Date.now();
    const timer = window.setInterval(function () {
      if (!wrap.parentNode || Date.now() - started > duration) { window.clearInterval(timer); return; }
      const box = wrap.getBoundingClientRect();
      for (let i = 0; i < 2; i += 1) {
        const dust = make("div", "fx-dust", sky);
        const size = rand(3, 8);
        dust.style.setProperty("--s", size.toFixed(1) + "px");
        const x = box.left + box.width * rand(0.03, 0.12);
        const y = box.top + box.height * rand(0.62, 0.86);
        const fall = rand(40, 130), drift = -rand(10, 70);
        dust.animate([
          { transform: "translate(" + x + "px," + y + "px) scale(1)", opacity: 1 },
          { transform: "translate(" + (x + drift * .5) + "px," + (y + fall * .4) + "px) scale(1.2)", opacity: .9, offset: .35 },
          { transform: "translate(" + (x + drift) + "px," + (y + fall) + "px) scale(.2)", opacity: 0 }
        ], { duration: rand(900, 1600), easing: "ease-out", fill: "both" });
        later(dust, 1700);
      }
    }, 55);
    return duration;
  }

  /* Szenenwechsel: Schneevorhang mit rollendem Baum, getauscht wird im verdeckten Moment */
  let wiping = false;
  function wipe(swap) {
    if (reduce || !layer || wiping) { swap(); return; }
    wiping = true;
    const panel = make("div", "fx-wipe", layer);
    const tree = image("tree-lying", "", panel);
    const w = window.innerWidth;
    const start = -(w * 1.24 + w * 0.6);
    const total = 1250;
    panel.animate([
      { transform: "translateX(" + start + "px)", easing: "cubic-bezier(.3,.1,.3,1)" },
      { transform: "translateX(0)", offset: .42 },
      { transform: "translateX(0)", offset: .5, easing: "cubic-bezier(.6,0,.9,.5)" },
      { transform: "translateX(" + (w * 1.3) + "px)" }
    ], { duration: total, fill: "both" });
    tree.animate([
      { transform: "rotate(-14deg) translateY(-1vh)" },
      { transform: "rotate(10deg) translateY(1.5vh)", offset: .5 },
      { transform: "rotate(-6deg) translateY(0)" }
    ], { duration: total, easing: "ease-in-out", fill: "both" });
    window.setTimeout(function () { try { swap(); } catch (e) { /* weiter */ } }, total * 0.46);
    window.setTimeout(function () { wiping = false; if (panel.parentNode) panel.parentNode.removeChild(panel); }, total + 100);
  }

  function shootingStar() {
    for (let i = 0; i < 2; i += 1) {
      const star = make("div", "fx-star", layer);
      star.style.setProperty("--x", rand(25, 80).toFixed(0) + "vw");
      star.style.setProperty("--y", rand(4, 26).toFixed(0) + "vh");
      const dx = -rand(260, 420), dy = rand(120, 220);
      star.animate([
        { transform: "translate(0,0) rotate(24deg) scaleX(.2)", opacity: 0 },
        { opacity: 1, offset: .2 },
        { transform: "translate(" + dx + "px," + dy + "px) rotate(24deg) scaleX(1)", opacity: 0 }
      ], { duration: 900 + i * 150, delay: i * 380, easing: "ease-in", fill: "both" });
      later(star, 2200);
    }
  }

  function baubles() {
    const count = window.innerWidth > 900 ? 7 : 5;
    for (let i = 0; i < count; i += 1) {
      const size = rand(52, 84);
      const hang = make("div", "fx-hang", layer);
      const len = rand(window.innerHeight * 0.08, window.innerHeight * 0.3);
      hang.style.setProperty("--x", ((i + 0.5) / count * 100 + rand(-4, 4)).toFixed(1) + "%");
      hang.style.setProperty("--s", size.toFixed(0) + "px");
      hang.style.setProperty("--len", len.toFixed(0) + "px");
      const swing = make("div", "swing", hang);
      make("i", "string", swing);
      image(pick(BAUBLES), "", swing);
      const delay = i * 140;
      hang.animate([
        { transform: "translateY(-130%)" },
        { transform: "translateY(0)", offset: .55, easing: "cubic-bezier(.3,1.6,.5,1)" },
        { transform: "translateY(0)", offset: .86 },
        { transform: "translateY(-130%)" }
      ], { duration: 4200, delay: delay, easing: "ease-out", fill: "both" });
      swing.animate([
        { transform: "rotate(0deg)" },
        { transform: "rotate(" + rand(7, 11).toFixed(1) + "deg)", offset: .35 },
        { transform: "rotate(-" + rand(6, 9).toFixed(1) + "deg)", offset: .55 },
        { transform: "rotate(" + rand(3, 5).toFixed(1) + "deg)", offset: .75 },
        { transform: "rotate(0deg)" }
      ], { duration: 4200, delay: delay + 500, easing: "ease-in-out", fill: "both" });
      later(hang, 4200 + delay + 700);
    }
  }

  function gust() {
    for (let i = 0; i < 22; i += 1) {
      const flake = make("img", "fx-flake", layer);
      flake.src = IMG + "snowflake.png";
      flake.alt = "";
      flake.style.setProperty("--y", rand(8, 88).toFixed(0) + "vh");
      flake.style.setProperty("--s", rand(14, 34).toFixed(0) + "px");
      flake.style.setProperty("--d", rand(2.4, 4).toFixed(2) + "s");
      flake.style.setProperty("--delay", rand(0, 1.2).toFixed(2) + "s");
      flake.style.setProperty("--dy", rand(-12, 18).toFixed(0) + "vh");
      later(flake, 5600);
    }
  }

  function aurora() {
    const band = make("div", "fx-aurora", layer);
    later(band, 8200);
  }

  const EVENTS = { sleigh: sleigh, star: shootingStar, baubles: baubles, gust: gust, aurora: aurora };

  function play(name) {
    if (reduce || !layer) return;
    const fn = EVENTS[name];
    if (!fn) return;
    lastEventAt = Date.now();
    try { fn(); } catch (error) { /* Deko darf nie das Spiel stören */ }
  }

  /* ---------------- Zufallsereignisse im Leerlauf ---------------- */

  function busy() {
    if (document.hidden) return true;
    if (document.querySelector(".is-rolling")) return true;
    return !!document.querySelector("dialog[open]");
  }

  function schedule() {
    if (timer) window.clearTimeout(timer);
    if (reduce) return;
    timer = window.setTimeout(function () {
      if (!busy() && Date.now() - lastEventAt > 12000) {
        play(pick(["sleigh", "star", "baubles", "gust", "aurora", "star"]));
      }
      schedule();
    }, rand(16000, 30000));
  }

  /* ---------------- Anbindung an die App ---------------- */

  function onView(id, game) {
    if (!started) return;
    setLevel(levelFor(game));
    document.body.setAttribute("data-view", id);
    const previous = currentView;
    currentView = id;
    if (id === previous) return;

    if (id === "viewGift" && game && game.history && game.history.length === 0 && previous === "viewSetup") {
      window.setTimeout(function () { play("sleigh"); }, 700);
    } else if (id === "viewCorrect") {
      window.setTimeout(function () { play("star"); }, 500);
    } else if (id === "viewWrong") {
      window.setTimeout(function () { play("gust"); }, 250);
    } else if (id === "viewFinished") {
      window.setTimeout(function () { play("sleigh"); }, 600);
      window.setTimeout(function () { play("baubles"); }, 2200);
      window.setTimeout(function () { play("star"); }, 4200);
      const card = document.querySelector(".finished-card");
      if (card && !card.querySelector(".finale-tree")) {
        const icon = card.querySelector(".message-icon");
        if (icon) icon.hidden = true;
        const tree = image("santa", "finale-tree", null);
        card.insertBefore(tree, card.firstChild);
      }
    }
  }

  function init() {
    if (started) return;
    started = true;
    layer = document.getElementById("fxLayer");
    drift = document.getElementById("drift");
    buildGarland();
    buildExtraFlakes();
    setLevel(levelFor(null));
    let resizeTimer = null;
    window.addEventListener("resize", function () {
      window.clearTimeout(resizeTimer);
      resizeTimer = window.setTimeout(buildGarland, 250);
    });
    schedule();
  }

  window.FX = { init: init, onView: onView, play: play, wipe: wipe };
})();
