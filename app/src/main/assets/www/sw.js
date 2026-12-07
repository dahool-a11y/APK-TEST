/* Offline-Cache. Die App benötigt zur Laufzeit keine Netzwerkverbindung. */
"use strict";

const CACHE_NAME = "weihnachtsabend-v13";
const ASSETS = [
  "./",
  "./index.html",
  "./styles.css",
  "./fx.css",
  "./js/fx.js",
  "./js/questions.js",
  "./js/engine.js",
  "./js/sounds.js",
  "./js/app.js",
  "./manifest.webmanifest",
  "./assets/icon.svg",
  "./assets/icon-192.png",
  "./assets/icon-512.png",
  "./assets/audio/intro.mp3",
  "./assets/audio/win.mp3",
  "./assets/audio/hohoho.mp3",
  "./assets/audio/question.mp3",
  "./assets/audio/fail.mp3"
];

self.addEventListener("install", function (event) {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then(function (cache) { return cache.addAll(ASSETS); })
      .then(function () { return self.skipWaiting(); })
  );
});

self.addEventListener("activate", function (event) {
  event.waitUntil(
    caches.keys()
      .then(function (keys) {
        return Promise.all(keys.map(function (key) {
          if (key !== CACHE_NAME) return caches.delete(key);
          return undefined;
        }));
      })
      .then(function () { return self.clients.claim(); })
  );
});

self.addEventListener("fetch", function (event) {
  if (event.request.method !== "GET") return;
  const url = new URL(event.request.url);
  if (url.origin !== self.location.origin) return;

  event.respondWith(
    caches.match(event.request).then(function (cached) {
      if (cached) return cached;
      return fetch(event.request).then(function (response) {
        if (!response || response.status !== 200 || response.type === "opaque") {
          return response;
        }
        const copy = response.clone();
        caches.open(CACHE_NAME).then(function (cache) {
          cache.put(event.request, copy);
        });
        return response;
      }).catch(function () {
        if (event.request.mode === "navigate") return caches.match("./index.html");
        return undefined;
      });
    })
  );
});
