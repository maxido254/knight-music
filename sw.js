// Offline support: keeps the admin page, the song list, covers and songs on this device.
const SHELL = 'kn-shell-v1';
const MEDIA = 'kn-media-v1';
const LIST = 'kn-list-v1';

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(SHELL)
    .then((c) => c.addAll(['./', 'styles.css', 'favicon.svg', 'manifest.webmanifest']))
    .then(() => self.skipWaiting()));
});
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));

/** Fresh copy when the internet works, the saved one when it is gone or very slow. */
async function networkFirst(request, cacheName, key) {
  const cache = await caches.open(cacheName);
  const saved = await cache.match(key);
  const fresh = fetch(request).then(async (r) => {
    if (r.status === 200) await cache.put(key, r.clone());
    return r;
  });
  if (!saved) return fresh;
  const slow = new Promise((ok) => setTimeout(() => ok(saved.clone()), 6000));
  return Promise.race([fresh.catch(() => saved.clone()), slow]);
}

/** The audio player asks for parts of a file, so cut those out of the saved copy. */
async function fromSaved(saved, range) {
  if (!range) return saved;
  const blob = await saved.blob();
  const m = /bytes=(\d*)-(\d*)/.exec(range) || [];
  let start = m[1] ? Number(m[1]) : 0;
  let end = m[2] ? Number(m[2]) : blob.size - 1;
  if (!m[1] && m[2]) { start = Math.max(0, blob.size - Number(m[2])); end = blob.size - 1; }
  end = Math.min(end, blob.size - 1);
  if (start > end) return new Response(null, { status: 416, headers: { 'Content-Range': `bytes */${blob.size}` } });
  return new Response(blob.slice(start, end + 1), {
    status: 206,
    headers: {
      'Content-Type': saved.headers.get('Content-Type') || 'audio/mpeg',
      'Content-Range': `bytes ${start}-${end}/${blob.size}`,
      'Content-Length': String(end - start + 1),
      'Accept-Ranges': 'bytes',
    },
  });
}

const saving = new Set();
/** A song or cover that was just used is kept for next time. */
async function keep(url) {
  if (saving.has(url)) return;
  saving.add(url);
  try {
    const r = await fetch(url, { mode: 'cors', cache: 'reload' });
    if (r.status === 200) await (await caches.open(MEDIA)).put(url, r);
  } catch {}
  saving.delete(url);
}

/** The player says when a song has finished. */
self.addEventListener('message', (e) => {
  const url = e.data?.keep;
  if (url) e.waitUntil(caches.match(url).then((saved) => saved || keep(url)));
});

self.addEventListener('fetch', (e) => {
  const req = e.request;
  if (req.method !== 'GET') return;
  const url = new URL(req.url);
  if (!url.protocol.startsWith('http') || url.hostname.endsWith('r2.cloudflarestorage.com')) return;

  if (/\/(library|songs)\.json$/.test(url.pathname)) {
    e.respondWith(networkFirst(req, LIST, url.origin + url.pathname));
  } else if (/\/(music|covers)\/[^/]+$/.test(url.pathname)) {
    e.respondWith(caches.open(MEDIA).then((c) => c.match(req.url)).then((saved) => {
      if (saved) return fromSaved(saved, req.headers.get('range'));
      if (url.pathname.includes('/covers/')) e.waitUntil(keep(req.url)); // covers are small
      return fetch(req); // songs are saved after they have played, so playing has the connection to itself
    }));
  } else if (url.origin === self.location.origin && url.href.startsWith(self.registration.scope)) {
    e.respondWith(networkFirst(req, SHELL, req.mode === 'navigate' ? './' : req.url));
  }
});
