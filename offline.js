// The Offline panel: saves every song on this device so the admin can play them without internet.
const MEDIA = 'kn-media-v1';
const SHELL = 'kn-shell-v1';

const h = (tag, props, ...kids) => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...kids);
  return el;
};
const read = (k) => { try { return localStorage.getItem(k) || ''; } catch { return ''; } };
const write = (k, v) => { try { localStorage.setItem(k, v); } catch {} };
const base = () => { try { return JSON.parse(read('kn_r2')).publicUrl.replace(/\/+$/, ''); } catch { return ''; } };
const size = (b) => (b >= 1073741824 ? `${(b / 1073741824).toFixed(2)} GB` : `${(b / 1048576).toFixed(1)} MB`);

const open = h('button', { className: 'ghost' }, 'Offline');
const status = h('p', { role: 'status' });
const space = h('p', { className: 'm' });
const fill = h('i');
const saveBtn = h('button', { className: 'btn primary' }, 'Save all songs');
const stopBtn = h('button', { className: 'btn', disabled: true }, 'Stop');
const clearBtn = h('button', { className: 'btn danger' }, 'Remove saved songs');
const auto = h('input', { type: 'checkbox', checked: read('kn_offline_auto') === 'on' });
const close = h('button', { className: 'btn' }, 'Close');
const dlg = h('dialog', {},
  h('h2', {}, 'Offline music'),
  status,
  h('div', { className: 'ubar' }, fill),
  space,
  h('label', { className: 'chk' }, auto, ' Save new songs automatically while this page is open'),
  h('div', { className: 'row mt' }, saveBtn, stopBtn, clearBtn, close),
  h('p', { className: 'm' }, 'Saving uses your internet data once. Playing saved songs uses none. Uploading, editing and deleting still need internet.'));
document.body.append(dlg);
document.querySelector('#acct').before(open);

let running = false;
let stopped = false;
let problem = '';

async function wanted() {
  const r = await fetch(`${base()}/library.json?t=${Date.now()}`, { cache: 'no-store' });
  if (!r.ok) throw new Error('Could not read the song list');
  const db = await r.json();
  const url = (p) => (p ? new URL(`${base()}/${p}`).href : '');
  const songs = (db.songs || []).map((s) => ({ file: url(s.file), cover: url(s.cover) }));
  const extra = Object.values(db.artistImages || {}).map(url);
  return { songs, all: new Set([...songs.flatMap((s) => [s.file, s.cover]), ...extra].filter(Boolean)) };
}

async function show() {
  const net = navigator.onLine ? 'Online' : 'Offline';
  if (!base()) { status.textContent = `${net}. Connect your bucket first.`; return; }
  try {
    const { songs } = await wanted();
    const cache = await caches.open(MEDIA);
    const have = new Set((await cache.keys()).map((r) => r.url));
    const n = songs.filter((s) => have.has(s.file)).length;
    status.textContent = `${net}. ${n} of ${songs.length} songs saved on this device.${problem ? ' ' + problem : ''}`;
    fill.style.width = `${songs.length ? (n / songs.length) * 100 : 0}%`;
    const est = await navigator.storage?.estimate?.();
    if (est) space.textContent = `Using ${size(est.usage)} of about ${size(est.quota)} this browser allows.`;
  } catch {
    status.textContent = `${net}. The song list is not saved yet: open this page once with internet.`;
  }
}

async function download(cache, url) {
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      const r = await fetch(url, { mode: 'cors', cache: 'reload' });
      if (r.status === 404) return false;
      if (r.status !== 200) throw new Error(`Error ${r.status}`);
      await cache.put(url, r); // fails as a whole if the connection drops, so no half songs are kept
      return true;
    } catch (e) {
      if (e.name === 'QuotaExceededError') throw e;
      await new Promise((ok) => setTimeout(ok, 1500 * (attempt + 1)));
    }
  }
  return false;
}

async function sync() {
  if (running || !base() || !navigator.onLine) return show();
  running = true; stopped = false; problem = '';
  saveBtn.disabled = true; stopBtn.disabled = false;
  let lock;
  try {
    await navigator.storage?.persist?.(); // ask the browser not to clear the songs by itself
    try { lock = await navigator.wakeLock?.request('screen'); } catch {}
    const { all } = await wanted();
    const cache = await caches.open(MEDIA);
    // Drop songs and covers that were deleted from the library.
    if (all.size) for (const k of await cache.keys()) if (!all.has(k.url)) await cache.delete(k);
    const have = new Set((await cache.keys()).map((r) => r.url));
    const todo = [...all].filter((u) => !have.has(u));
    let failed = 0;
    for (const [i, url] of todo.entries()) {
      if (stopped || !navigator.onLine) break;
      status.textContent = `Saving file ${i + 1} of ${todo.length}…`;
      fill.style.width = `${(i / todo.length) * 100}%`;
      if (!(await download(cache, url))) failed++;
    }
    if (failed) problem = `${failed} file(s) failed. Press Save all songs to try again.`;
  } catch (e) {
    problem = e.name === 'QuotaExceededError' ? 'This device is out of space.' : 'Saving stopped. It carries on from here next time.';
  }
  try { await lock?.release(); } catch {}
  running = false;
  saveBtn.disabled = false; stopBtn.disabled = true;
  await show();
}

/** Keeps the page's own files too, so it opens with no internet after the first visit. */
async function saveShell() {
  try {
    await navigator.serviceWorker.ready;
    const cache = await caches.open(SHELL);
    const urls = performance.getEntriesByType('resource').map((e) => e.name)
      .filter((u) => u.startsWith(location.origin) && /\.(js|css|svg|wasm|webmanifest)(\?|$)/.test(u));
    for (const u of new Set(urls)) if (!(await cache.match(u))) await cache.add(u).catch(() => {});
  } catch {}
}

open.addEventListener('click', () => { dlg.showModal(); show(); });
close.addEventListener('click', () => dlg.close());
saveBtn.addEventListener('click', sync);
stopBtn.addEventListener('click', () => { stopped = true; });
clearBtn.addEventListener('click', async () => {
  stopped = true; auto.checked = false; write('kn_offline_auto', 'off');
  await caches.delete(MEDIA);
  show();
});
auto.addEventListener('change', () => { write('kn_offline_auto', auto.checked ? 'on' : 'off'); if (auto.checked) sync(); });

const refresh = () => { open.textContent = navigator.onLine ? 'Offline' : 'Offline mode'; if (auto.checked) sync(); else if (dlg.open) show(); };
addEventListener('online', refresh);
addEventListener('offline', refresh);
setInterval(() => { if (auto.checked) sync(); }, 5 * 60_000);

if ('serviceWorker' in navigator && window.caches) {
  navigator.serviceWorker.register('sw.js').then(() => {
    addEventListener('load', saveShell);
    setTimeout(saveShell, 4000);
    refresh();
  }).catch(() => { open.hidden = true; });
} else {
  open.hidden = true;
}
