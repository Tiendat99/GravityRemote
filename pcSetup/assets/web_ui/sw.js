const CACHE_NAME = "gravity-pwa-v2.2.0";
const SHELL_ASSETS = [
  "/",
  "/style.css",
  "/app.js",
  "/manifest.json",
  "/icons/icon-192.svg",
  "/icons/icon-512.svg",
  "/icons/icon-maskable.svg"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(SHELL_ASSETS)).then(() => self.skipWaiting())
  );
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    ).then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return;
  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname.startsWith("/api/") || url.pathname.startsWith("/ws/")) return;

  event.respondWith(
    caches.match(req).then((cached) => {
      const net = fetch(req)
        .then((resp) => {
          if (resp && resp.ok && resp.type === "basic") {
            const clone = resp.clone();
            caches.open(CACHE_NAME).then((c) => c.put(req, clone)).catch(() => {});
          }
          return resp;
        })
        .catch(() => cached);
      return cached || net;
    })
  );
});

const KIND_TEXT = {
  approval_required: {
    title: "Gravity Remote · Approval Needed",
    body: "An AI session on your PC requires approval. Tap to review.",
    requireInteraction: true
  },
  turn_complete: {
    title: "Gravity Remote · Turn Complete",
    body: "AI finished replying on your PC.",
    requireInteraction: false
  },
  session_error: {
    title: "Gravity Remote · Session Error",
    body: "An active session encountered an error. Tap to inspect.",
    requireInteraction: false
  },
  quota_near_limit: {
    title: "Gravity Remote · Quota Near Limit",
    body: "A CLI provider is approaching its usage limit.",
    requireInteraction: false
  },
  schedule_attention: {
    title: "Gravity Remote · Schedule Attention",
    body: "A scheduled task requires your attention.",
    requireInteraction: true
  },
  test_wakeup: {
    title: "Gravity Remote · Push OK",
    body: "Zero-Payload Web Push is working (0 bytes of source code).",
    requireInteraction: false
  }
};

self.addEventListener("push", (event) => {
  let payload = null;
  try {
    payload = event.data ? event.data.json() : null;
  } catch {
    payload = null;
  }
  const kind = payload && payload.v === 1 && typeof payload.kind === "string"
    ? payload.kind
    : "approval_required";
  const meta = KIND_TEXT[kind] || KIND_TEXT.approval_required;
  const sessionId = payload && typeof payload.session_id === "string" ? payload.session_id : "";
  const provider = payload && typeof payload.provider === "string" ? payload.provider : "antigravity";

  event.waitUntil(
    self.registration.showNotification(meta.title, {
      body: meta.body,
      icon: "/icons/icon-192.svg",
      badge: "/icons/icon-192.svg",
      tag: sessionId ? `gr_${kind}_${sessionId}` : `gr_${kind}`,
      requireInteraction: meta.requireInteraction,
      data: { sessionId, provider, kind }
    })
  );
});

self.addEventListener("notificationclick", (event) => {
  event.notification.close();
  const data = event.notification.data || {};
  const sessionId = data.sessionId || "";
  const provider = data.provider || "";
  const qs = sessionId
    ? `/?session=${encodeURIComponent(sessionId)}${provider ? `&provider=${encodeURIComponent(provider)}` : ""}`
    : "/";

  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((clients) => {
      for (const client of clients) {
        if ("focus" in client) {
          client.postMessage({ type: "gravity_deeplink", sessionId, provider });
          return client.focus();
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(qs);
      }
      return undefined;
    })
  );
});
