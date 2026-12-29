import { songKey, duplicateGroups } from './dupes.js?v=32';
import { parseBlob, selectCover } from './vendor/music-metadata.js';
import { cleanTitle, parseFilename } from './namer.js?v=32';
import { signRequest } from './sigv4.js?v=32';
import { GENRES, songGenre } from './genres.js?v=32';
import { autoSort, forgetTried } from './sorter.js?v=32';
import { splitNameOnline } from './lookup.js?v=32';
import { findArtistPicture, fetchImage } from './finder.js?v=32';
import { VIDEO_EXTS, toMp3, shrinkImage, videoFrame, generatedCover } from './media.js?v=32';

const AUDIO_EXTS = ['mp3', 'm4a', 'aac', 'flac', 'ogg', 'oga', 'opus', 'wav', 'wma', 'aiff', 'aif'];
const ALL_EXTS = [...AUDIO_EXTS, ...VIDEO_EXTS];
const $ = (s, r = document) => r.querySelector(s);

// ------------------------------------------------------------------ helpers
function h(tag, props, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'style') Object.assign(el.style, v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
}
const store = {
  get: (k) => { try { return localStorage.getItem(k) || ''; } catch { return ''; } },
  set: (k, v) => { try { v ? localStorage.setItem(k, v) : localStorage.removeItem(k); } catch {} },
};
function toast(msg) {
  const t = h('div', { class: 'toast' }, msg);
  $('#toasts').append(t);
  setTimeout(() => t.remove(), 5000);
}
const fmtDur = (s) => `${Math.floor(s / 60)}:${String(Math.round(s % 60)).padStart(2, '0')}`;
const fmtSize = (b) => (b >= 1073741824 ? `${(b / 1073741824).toFixed(2)} GB` : b >= 1048576 ? `${(b / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(b / 1024))} KB`);
const fmtDate = (t) => (t ? new Date(t).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : '');
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');

export function nameKey(s) {
  return String(s || '').normalize('NFKD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/\s+/g, ' ').trim();
}
const clean = (s, n = 200) => String(s ?? '').replace(/[\u0000-\u001f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, n);
// "Artist feat. Someone" -> "Artist"
export function primaryName(s) {
  return clean(s).replace(/\s+(feat\.?|ft\.?|featuring)\s+.*$/i, '').replace(/\s*[\(\[]\s*(feat\.?|ft\.?|featuring)\s+.*$/i, '').trim();
}

/** "A feat. B", "A x B", "A; B" -> ["A","B"]. Commas only split when the person typed the list themselves. */
export function parseCredit(str, comma = false) {
  const sep = comma ? /\s*(?:;|\/|,|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+|\s+x\s+|×)\s*/i : /\s*(?:;|\/|\s+feat\.?\s+|\s+ft\.?\s+|\s+featuring\s+|\s+x\s+|×)\s*/i;
  const out = [], seen = new Set();
  for (const part of clean(str).replace(/[\(\[]\s*(feat\.?|ft\.?|featuring)\s+/gi, ' feat. ').replace(/[\)\]]\s*$/, '').split(sep)) {
    const n = clean(part);
    if (n && !seen.has(nameKey(n))) { seen.add(nameKey(n)); out.push(n); }
  }
  return out;
}
/** Use the spelling already in the library, so "burna boy" and "Burna Boy" are one artist. */
function canonNames(names, extra = []) {
  const known = new Map();
  for (const s of [...state.songs, ...extra]) for (const n of artistsOf(s)) if (!known.has(nameKey(n))) known.set(nameKey(n), n);
  const out = [], seen = new Set();
  for (const n of names) {
    const k = nameKey(n);
    if (!k || seen.has(k)) continue;
    seen.add(k);
    out.push(known.get(k) || n);
  }
  return out.length ? out : ['Unknown Artist'];
}
const artistsOf = (s) => (s.artists && s.artists.length ? s.artists : [s.artist]);

// ------------------------------------------------------------------ state
function loadCfg() { try { return JSON.parse(store.get('kn_r2') || '{}'); } catch { return {}; } }
const state = {
  cfg: loadCfg(), // { account, bucket, accessKey, secretKey, publicUrl }
  view: 'upload',
  songs: [],
  images: {},
  used: null,
  queue: [],
  filter: '',
  publishing: false,
  compress: store.get('kn_compress') !== 'off',
  auto: store.get('kn_auto') !== 'off',
  busy: 0,
  kbps: Number(store.get('kn_kbps')) || 128,
};
const signedIn = () => !!(state.cfg.account && state.cfg.bucket && state.cfg.accessKey && state.cfg.secretKey && state.cfg.publicUrl);
const pub = (path) => (path ? `${state.cfg.publicUrl.replace(/\/+$/, '')}/${path}` : '');

// ------------------------------------------------------------------ storage (Cloudflare R2, S3 API)
async function s3(method, key, { body, type, cache, query, ifMatch, ifNoneMatch } = {}) {
  const { account, bucket, accessKey, secretKey } = state.cfg;
  const url = `https://${account}.r2.cloudflarestorage.com/${bucket}${key ? '/' + key : ''}${query ? '?' + query : ''}`;
  const extra = {};
  if (type) extra['content-type'] = type;
  if (cache) extra['cache-control'] = cache;
  if (ifMatch) extra['if-match'] = ifMatch;
  if (ifNoneMatch) extra['if-none-match'] = ifNoneMatch;
  // A busy moment on the network or R2 shows up in the browser as a failed fetch ("CORS error"): try again a few times, freshly signed.
  let r;
  for (let attempt = 0; ; attempt++) {
    const headers = await signRequest({ method, url, headers: extra, accessKey, secretKey });
    try {
      r = await fetch(url, { method, headers, body });
      if ((r.status === 429 || r.status >= 500) && attempt < 3) { await new Promise((ok) => setTimeout(ok, 1000 * 2 ** attempt)); continue; }
      break;
    } catch (e) {
      // Internet gone (wifi dropped, laptop slept): wait for it to come back instead of failing every song.
      if (!navigator.onLine) await new Promise((ok) => { const f = () => { removeEventListener('online', f); ok(); }; addEventListener('online', f); setTimeout(f, 120000); });
      if (attempt >= 5) throw new Error(`Could not reach R2 (${navigator.onLine ? 'R2 or the network was busy' : 'no internet'}; ${e?.message || 'fetch failed'}). Your files are kept: press Publish again.`);
      await new Promise((ok) => setTimeout(ok, 1500 * 2 ** Math.min(attempt, 4)));
    }
  }
  if (!r.ok && !(method === 'GET' && r.status === 404)) {
    const text = await r.text().catch(() => '');
    const code = (text.match(/<Code>(.*?)<\/Code>/) || [])[1] || r.status;
    const err = new Error(r.status === 403 ? `R2 refused the request (${code}). Check the access keys and that they can write to the bucket.` : `R2 error: ${code}`);
    err.status = r.status;
    throw err;
  }
  return r;
}

const LIB = 'library.json'; // what the app reads. songs.json is the old copy for old app versions.
const strongTag = (t) => (t ? t.replace(/^W\//, '') : t);
async function readDb() {
  // The tag is read first (HEAD gives the stored object's real tag, GET may come back compressed with a weak one).
  // If someone saves between the two calls, our write is refused and we simply retry.
  let tag;
  try { tag = strongTag((await s3('HEAD', LIB)).headers.get('etag')) || undefined; } catch {}
  const r = await s3('GET', LIB);
  if (r.status === 404) {
    // First time on library.json: start from the old songs.json list, and create the new file on the next write.
    const old = await s3('GET', 'songs.json');
    const seed = old.status === 404 ? { version: 1, songs: [], artistImages: {} } : JSON.parse(await old.text());
    seed.artistImages = seed.artistImages || {};
    seed._etag = tag ? undefined : null;
    return seed;
  }
  const db = JSON.parse(await r.text());
  db.artistImages = db.artistImages || {};
  db._etag = tag || strongTag(r.headers.get('etag')) || undefined; // undefined: cannot check (save anyway)
  return db;
}
async function writeDb(db) {
  db.updatedAt = Date.now();
  const etag = db._etag;
  delete db._etag;
  // Only write if nobody else saved since we read it (R2 answers 412 otherwise).
  const body = JSON.stringify(db);
  await s3('PUT', LIB, { body, type: 'application/json', cache: 'no-cache',
    ...(etag === null ? { ifNoneMatch: '*' } : etag ? { ifMatch: etag } : {}) });
  // Old app versions read songs.json. Keep it current unless you switched them off on the App updates page.
  try {
    const a = await s3('GET', 'app.json');
    const legacy = a.status === 404 ? true : JSON.parse(await a.text()).legacy !== false;
    if (legacy) await s3('PUT', 'songs.json', { body, type: 'application/json', cache: 'no-cache' });
  } catch {}
  state.songs = db.songs;
  state.images = db.artistImages || {};
}
const LIMIT = 10 * 1024 ** 3; // R2 free tier
let usageTimer, usageAt = 0;
/** The storage meter lists the whole bucket, so after saves it updates once things go quiet. */
function refreshUsageSoon() { clearTimeout(usageTimer); usageTimer = setTimeout(refreshUsage, 10000); }
async function refreshUsage() {
  if (!signedIn()) return;
  usageAt = Date.now();
  try {
    let total = 0, token = '';
    do {
      const r = await s3('GET', '', { query: `list-type=2&max-keys=1000${token ? '&continuation-token=' + encodeURIComponent(token) : ''}` });
      const xml = await r.text();
      for (const m of xml.matchAll(/<Size>(\d+)<\/Size>/g)) total += Number(m[1]);
      token = (xml.match(/<NextContinuationToken>(.*?)<\/NextContinuationToken>/) || [])[1] || '';
      if (!/<IsTruncated>true<\/IsTruncated>/.test(xml)) token = '';
    } while (token);
    state.used = total;
  } catch { state.used = null; }
  renderUsage();
}
function renderUsage() {
  const el = $('#usage');
  if (!el) return;
  if (state.used == null) { el.hidden = true; return; }
  el.hidden = false;
  const pct = Math.min(100, (state.used / LIMIT) * 100);
  el.classList.toggle('warn', pct > 90);
  const artists = new Set(state.songs.flatMap((x) => artistsOf(x).map(nameKey))).size;
  $('#usage-text').textContent = `${state.songs.length} songs · ${artists} artists · Storage: ${fmtSize(state.used)} of 10 GB`;
  $('#usage-bar').style.width = `${pct}%`;
}

async function loadSongs() {
  if (!signedIn()) return;
  try {
    let r = await fetch(`${pub(LIB)}?t=${Date.now()}`, { cache: 'no-store' });
    let migrate = false;
    if (r.status === 404) { r = await fetch(`${pub('songs.json')}?t=${Date.now()}`, { cache: 'no-store' }); migrate = r.ok; }
    const j = r.ok ? await r.json() : {};
    if (migrate) save({ mutate: (x) => x }).catch(() => {});
    state.songs = j.songs || [];
    state.images = j.artistImages || {};
  } catch { state.songs = []; state.images = {}; }
  if (state.used == null || Date.now() - usageAt > 300000) refreshUsage();
  startSorting();
}

/**
 * Uploads the files first, then rewrites songs.json from the latest copy in the bucket,
 * then deletes removed files. The app never sees a song whose file is missing.
 */
async function save({ add = [], remove = [], mutate }) {
  for (const f of add) await s3('PUT', f.key, { body: f.body, type: f.type, cache: 'public, max-age=31536000, immutable' });
  let db, lastTag, skipCheck = false;
  for (let attempt = 0; ; attempt++) {
    db = mutate(await readDb());
    // Refused although the list did not change since the last try: the check itself is not working here, so save without it.
    if (attempt > 0 && db._etag !== undefined && db._etag === lastTag) skipCheck = true;
    lastTag = db._etag;
    if (skipCheck) db._etag = undefined;
    try { await writeDb(db); break; }
    catch (e) {
      // Another admin saved at the same moment: read the new list and apply the change again.
      if (e.status !== 412 || attempt >= 8) throw e.status === 412 ? new Error('Another admin is saving right now. Try again in a moment.') : e;
      await new Promise((r) => setTimeout(r, 150 + Math.random() * 450 * (attempt + 1)));
    }
  }
  for (const k of remove) await s3('DELETE', k);
  refreshUsageSoon();
  return db;
}

// ------------------------------------------------------------------ reading files
const extOf = (name) => (name.split('.').pop() || '').toLowerCase();

async function readTags(file) {
  let md = null;
  try { md = await parseBlob(file, { duration: true }); } catch {}
  const c = md?.common || {};
  const guess = parseFilename(file.name);
  const names = [];
  const add = (n) => { for (const p of parseCredit(n)) if (!names.some((x) => nameKey(x) === nameKey(p))) names.push(p); };
  (c.artists || []).forEach(add);
  if (!names.length) add(clean(c.artist));
  let title = cleanTitle(clean(c.title)) || guess.title;
  if (names.length) guess.feat.forEach(add);
  else if (guess.hasArtist) guess.artists.forEach(add);
  else {
    // The name does not say who sings (e.g. "ckay love nwantiti remix"): ask the music catalogue who starts it.
    const hit = await splitNameOnline(guess.title, nameKey);
    if (hit) { add(hit.artist); title = hit.title; guess.feat.forEach(add); }
  }
  const albumArtist = primaryName(clean(c.albumartist));
  if (albumArtist && !names.some((x) => nameKey(x) === nameKey(albumArtist))) names.unshift(albumArtist);
  if (!names.length) names.push('Unknown Artist');
  const artist = names[0];
  let cover = null;
  const pic = md ? selectCover(c.picture) : null;
  if (pic?.data?.length) {
    const type = (pic.format || '').toLowerCase();
    const ext = type.includes('png') ? 'png' : type.includes('gif') ? 'gif' : type.includes('webp') ? 'webp' : 'jpg';
    cover = { bytes: new Uint8Array(pic.data), ext, mime: ext === 'jpg' ? 'image/jpeg' : `image/${ext}` };
  }
  return {
    title: title || cleanTitle(file.name) || file.name,
    artist, artists: names, credit: names.length > 1 ? names.join(', ') : artist,
    album: clean(c.album),
    year: c.year || null,
    genre: clean(c.genre?.[0], 60),
    durationSec: Math.round((md?.format?.duration || 0) * 10) / 10,
    cover,
  };
}

const toB64 = (u8) => {
  let s = '';
  for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
  return btoa(s);
};

let renderTimer = 0;
const renderSoon = () => { if (!renderTimer) renderTimer = setTimeout(() => { renderTimer = 0; render(); }, 250); };

const withTimeout = (p, ms, msg) => new Promise((ok, no) => { const t = setTimeout(() => no(new Error(msg)), ms); p.then((v) => { clearTimeout(t); ok(v); }, (e) => { clearTimeout(t); no(e); }); });

// While files are being converted or uploaded, ask the computer not to go to sleep (a sleeping PC cuts the network and freezes conversions).
let wakeLock = null;
async function syncWake() {
  const need = state.busy > 0 || state.publishing;
  try {
    if (need && !wakeLock && navigator.wakeLock && document.visibilityState === 'visible') {
      wakeLock = await navigator.wakeLock.request('screen');
      wakeLock.addEventListener('release', () => { wakeLock = null; });
    } else if (!need && wakeLock) { await wakeLock.release(); wakeLock = null; }
  } catch {}
}
document.addEventListener('visibilitychange', () => syncWake());

async function addFiles(files) {
  const list = [...files].filter((f) => ALL_EXTS.includes(extOf(f.name)));
  const skipped = files.length - list.length;
  if (skipped) toast(`${skipped} file(s) skipped: not a music or video file`);
  state.busy++; syncWake();
  try { await processFiles(list); } finally { state.busy--; syncWake(); autoPublishSoon(); }
}

async function processFiles(list) {
  for (const file of list) {
    const q = { file, status: 'reading', meta: null, id: '', note: '' };
    state.queue.push(q);
    render();
    try {
      const buf = await file.arrayBuffer();
      q.id = hex(await crypto.subtle.digest('SHA-256', buf)).slice(0, 16);
      const ext = extOf(file.name);
      const isVideo = VIDEO_EXTS.includes(ext);
      q.meta = await readTags(file);
      const dup = state.songs.some((s) => s.id === q.id) || state.queue.some((o) => o !== q && o.id === q.id);
      if (dup) { q.status = 'dup'; q.note = 'Already in the library'; render(); continue; }

      // Video -> MP3, and optionally shrink songs that are bigger than the chosen quality needs.
      const kbpsNow = q.meta.durationSec ? (file.size * 8) / q.meta.durationSec / 1000 : Infinity;
      const needsConvert = isVideo || (state.compress && kbpsNow > state.kbps * 1.15);
      q.out = { blob: file, ext, durationSec: q.meta.durationSec };
      if (needsConvert) {
        q.status = 'converting'; q.note = isVideo ? 'Taking the sound out of the video…' : `Shrinking to ${state.kbps} kbps…`; render();
        const conv = () => withTimeout(toMp3(file, state.kbps, (p) => { q.note = `${isVideo ? 'Converting' : 'Shrinking'}… ${Math.round(p * 100)}%`; renderSoon(); }), 4 * 60_000 + (q.meta.durationSec || 0) * 1000, 'Conversion took too long, skipped');
        let r;
        try { r = await conv(); } catch (e) { if (!/too long|took/i.test(e.message)) throw e; q.note = 'Trying again…'; render(); r = await conv(); }
        q.out = { blob: r.blob, ext: 'mp3', durationSec: r.durationSec };
        q.meta.durationSec = q.meta.durationSec || r.durationSec;
        q.note = `${fmtSize(file.size)} → ${fmtSize(r.blob.size)}`;
      }

      // Cover: video frame, else the tagged picture (shrunk), else a generated design.
      let coverBytes = null;
      if (isVideo) coverBytes = await videoFrame(file);
      if (!coverBytes && q.meta.cover) { try { coverBytes = await shrinkImage(new Blob([q.meta.cover.bytes], { type: q.meta.cover.mime })); } catch {} }
      if (!coverBytes) coverBytes = await generatedCover(q.meta.title, q.meta.artist);
      q.meta.cover = { bytes: coverBytes, ext: 'jpg', mime: 'image/jpeg' };
      q.status = 'ready';
      if (sameName(q)) { q.status = 'dup'; q.named = true; q.note = 'A song with this name and artist is already here'; }
    } catch (e) {
      q.status = 'error';
      q.note = e.message || 'Could not read this file';
    }
    render();
  }
}

/** Is this queued song already in the library, or earlier in the queue, under the same name and artist? */
function sameName(q) {
  const k = songKey(q.meta);
  if (!k) return false;
  const before = state.queue.slice(0, state.queue.indexOf(q)).filter((o) => o.meta && ['ready', 'uploading', 'saving', 'done'].includes(o.status));
  return state.songs.some((s) => s.id !== q.id && songKey(s) === k) || before.some((o) => songKey(o.meta) === k);
}

function duplicatesDialog() {
  const dlg = $('#dlg');
  const picks = [];
  const groups = duplicateGroups(state.songs).map(([keep, ...rest]) => h('div', { class: 'mt' },
    h('div', { class: 't' }, `${keep.title} · ${keep.credit || keep.artist}`),
    h('div', { class: 'm' }, `Keeping the first one (${fmtDur(keep.durationSec)}, added ${fmtDate(keep.addedAt)})`),
    rest.map((x) => {
      // Very different lengths usually mean a different version, so those are not ticked for you.
      const close = Math.abs((x.durationSec || 0) - (keep.durationSec || 0)) <= 15;
      const box = h('input', { type: 'checkbox', checked: close });
      picks.push({ song: x, box });
      return h('label', { class: 'chk' }, box, ` Delete the copy: ${fmtDur(x.durationSec)}, added ${fmtDate(x.addedAt)}${close ? '' : ' (length differs, check first)'}`);
    })));
  const del = h('button', { class: 'btn danger', onclick: async () => {
    const gone = picks.filter((p) => p.box.checked).map((p) => p.song);
    if (!gone.length) return dlg.close();
    del.disabled = true; del.textContent = 'Deleting…';
    const ids = new Set(gone.map((x) => x.id));
    const stays = state.songs.filter((x) => !ids.has(x.id));
    const used = new Set([...stays.flatMap((x) => [x.file, x.cover]), ...Object.values(state.images)]);
    try {
      await save({
        remove: [...new Set(gone.flatMap((x) => [x.file, x.cover]).filter((k) => k && !used.has(k)))],
        mutate: (j) => { j.songs = j.songs.filter((x) => !ids.has(x.id)); return j; },
      });
      state.songs = stays;
      toast(`${gone.length} duplicate${gone.length === 1 ? '' : 's'} deleted`);
      dlg.close(); render();
    } catch (e) { toast(e.message); del.disabled = false; del.textContent = 'Delete ticked copies'; }
  } }, 'Delete ticked copies');
  dlg.replaceChildren(h('h2', null, 'Duplicate songs'), ...groups,
    h('div', { class: 'row mt' }, del, h('button', { class: 'btn', onclick: () => dlg.close() }, 'Cancel')));
  dlg.showModal();
}

function pickImage() {
  return new Promise((res) => {
    const i = h('input', { type: 'file', accept: 'image/*' });
    i.onchange = () => res(i.files[0] || null);
    i.addEventListener('cancel', () => res(null));
    i.click();
  });
}

async function changeQueueCover(q) {
  const f = await pickImage();
  if (!f) return;
  try { q.meta.cover = { bytes: await shrinkImage(f), ext: 'jpg', mime: 'image/jpeg' }; q.customCover = true; render(); }
  catch { toast('Could not read that picture'); }
}

// Publishes by itself once every file has been read / converted, after a short pause so a quick edit is still possible.
let autoTimer = 0;
function autoPublishSoon() {
  clearTimeout(autoTimer);
  if (!state.auto || state.busy > 0 || state.publishing || !signedIn()) return render();
  if (!state.queue.some((q) => q.status === 'ready')) return render();
  state.autoAt = Date.now() + 8000;
  autoTimer = setTimeout(() => { state.autoAt = 0; if (state.auto && state.busy === 0) publish(); }, 8000);
  render();
}

async function publish() {
  // Songs that failed while uploading (network, R2 busy) are tried again too.
  state.queue.forEach((q) => { if (q.status === 'error' && q.out && q.meta && q.uploadFailed) q.status = 'ready'; });
  const ready = state.queue.filter((q) => q.status === 'ready');
  if (!ready.length || state.publishing) return;
  state.publishing = true; syncWake();
  render();
  let done = 0;
  const coverSeen = new Set(state.songs.map((s) => s.cover).filter(Boolean));
  // Song files are uploaded one by one, but the song list (library.json) is saved once per 10 songs.
  // Saving it after every single song meant ~6 requests per song and hit R2's one-write-per-second limit on that file.
  let batch = [];
  const flush = async () => {
    if (!batch.length) return;
    const items = batch; batch = [];
    try {
      await save({ mutate: (j) => { for (const { song } of [...items].reverse()) if (!j.songs.some((x) => x.id === song.id)) j.songs.unshift(song); return j; } });
      for (const { q } of items) { q.status = 'done'; q.out = null; if (q.meta) q.meta.cover = null; done++; }
    } catch (e) {
      for (const { q } of items) { q.status = 'error'; q.uploadFailed = true; q.note = e.message; }
      toast(e.message);
      throw e;
    }
  };
  try {
    for (const q of ready) {
      if (!q.named && sameName(q)) { q.status = 'dup'; q.named = true; q.note = 'A song with this name and artist is already here'; render(); continue; }
      q.status = 'uploading';
      render();
      try {
        const ext = q.out.ext, m = q.meta;
        m.title = clean(m.title) || q.file.name;
        m.artists = canonNames(m.artists, ready.filter((o) => o !== q && o.status === 'done').map((o) => o.meta));
        m.artist = m.artists[0]; m.credit = m.artists.join(', ');
        const file = `music/${q.id}.${ext}`;
        const put = (key, body, type) => s3('PUT', key, { body, type, cache: 'public, max-age=31536000, immutable' });
        await put(file, q.out.blob, ext === 'mp3' ? 'audio/mpeg' : (q.file.type || 'audio/mpeg'));
        let cover = null;
        if (m.cover) {
          const hash = hex(await crypto.subtle.digest('SHA-1', m.cover.bytes)).slice(0, 20);
          cover = `covers/${hash}.${m.cover.ext}`;
          if (!coverSeen.has(cover)) { await put(cover, new Blob([m.cover.bytes], { type: m.cover.mime }), m.cover.mime); coverSeen.add(cover); }
        }
        const song = { id: q.id, title: m.title, artist: m.artist, artists: m.artists, credit: m.credit, album: m.album, year: m.year, genre: m.genre,
          durationSec: m.durationSec || q.out.durationSec, size: q.out.blob.size, format: ext, file, cover, addedAt: Date.now(), addedBy: state.cfg.name || '' };
        q.status = 'saving';
        batch.push({ q, song });
        if (batch.length >= 10) await flush();
      } catch (e) {
        if (q.status !== 'error') { q.status = 'error'; q.uploadFailed = true; q.note = e.message; toast(e.message); }
        if (e.status === 403) break; // keys refused: no point trying the rest
        await new Promise((ok) => setTimeout(ok, 3000)); // let the connection recover before the next song
      }
      render();
    }
    try { await flush(); } catch {}
  } finally { /* state reset below */ }
  state.publishing = false; syncWake();
  state.autoAt = 0;
  if (done) toast(`${done} song${done > 1 ? 's' : ''} published. The app sees them right away.`);
  render();
  if (state.auto && state.queue.some((q) => q.status === 'error' && q.uploadFailed) && (state.retryRounds = (state.retryRounds || 0) + 1) <= 6) {
    toast('Some songs did not upload. Trying again in 30 seconds…');
    clearTimeout(autoTimer); autoTimer = setTimeout(() => publish(), 30000); // network/R2 hiccup: try the leftovers again
  } else if (!state.queue.some((q) => q.status === 'error' && q.uploadFailed)) state.retryRounds = 0;
  if (done) autoPublishSoon(); // more files may have finished while this batch was uploading
  if (done) startSorting();
}

// ------------------------------------------------------------------ views
function coverStyle(path) { return path ? { backgroundImage: `url("${pub(path)}")` } : {}; }

function loginDialog() {
  const dlg = $('#dlg');
  const c = state.cfg;
  const field = (k, label, type = 'text', ph = '') => { const i = h('input', { type, value: c[k] || '', placeholder: ph }); return [h('label', null, label), i, i]; };
  const f = { name: field('name', 'Your name', 'text', ''), account: field('account', 'Cloudflare Account ID', 'text', '32 letters and digits'), bucket: field('bucket', 'Bucket name', 'text', 'knight-music'),
    accessKey: field('accessKey', 'Access Key ID', 'text'), secretKey: field('secretKey', 'Secret Access Key', 'password'),
    publicUrl: field('publicUrl', 'Public bucket URL', 'text', 'https://pub-xxxxxxxx.r2.dev') };
  dlg.replaceChildren(
    h('h2', null, 'Connect your R2 bucket'),
    ...Object.values(f).map((x) => [x[0], x[1]]).flat(),
    h('div', { class: 'row mt' },
      h('button', { class: 'btn primary', onclick: async () => {
        const next = {}; for (const [k, x] of Object.entries(f)) next[k] = x[2].value.trim();
        next.name = clean(next.name, 40);
        if (!next.name) { toast('Type your name'); return; }
        next.publicUrl = next.publicUrl.replace(/\/+$/, '');
        if (next.publicUrl && !/^https?:\/\//.test(next.publicUrl)) next.publicUrl = 'https://' + next.publicUrl;
        const old = state.cfg; state.cfg = next;
        try { await readDb(); store.set('kn_r2', JSON.stringify(next)); await loadSongs(); dlg.close(); toast('Connected'); render(); }
        catch (e) { state.cfg = old; toast(e.message); }
      } }, 'Connect'),
      h('button', { class: 'btn', onclick: () => dlg.close() }, 'Cancel')));
  dlg.showModal();
}

function viewUpload() {
  const input = h('input', { type: 'file', multiple: true, accept: ALL_EXTS.map((e) => `.${e}`).join(','), hidden: true, onchange: (e) => { addFiles(e.target.files); e.target.value = ''; } });
  const drop = h('div', { class: 'drop', onclick: () => input.click() },
    h('b', null, 'Drop music or video files here'), h('small', null, 'or click to choose'), input);
  drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
  drop.addEventListener('dragleave', () => drop.classList.remove('over'));
  drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); addFiles(e.dataTransfer.files); });

  const ready = state.queue.filter((q) => q.status === 'ready' || (q.status === 'error' && q.uploadFailed && q.out)).length;
  const label = { reading: 'Reading…', converting: 'Converting…', ready: 'Ready', dup: 'Duplicate', uploading: 'Uploading…', saving: 'Saving…', done: 'Published', error: 'Failed' };
  const cls = { converting: 'warn', ready: 'ok', done: 'ok', dup: 'warn', error: 'bad' };
  return h('div', null,
    h('h1', null, 'Upload music'),
    h('div', { class: 'card opts' },
      h('label', { class: 'chk' }, h('input', { type: 'checkbox', checked: state.compress, onchange: (e) => { state.compress = e.target.checked; store.set('kn_compress', e.target.checked ? 'on' : 'off'); } }), ' Make songs smaller'),
      h('select', { onchange: (e) => { state.kbps = Number(e.target.value); store.set('kn_kbps', String(state.kbps)); } },
        [[96, '96 kbps · smallest'], [128, '128 kbps · good (recommended)'], [192, '192 kbps · high quality']].map(([v, t]) => h('option', { value: v, selected: v === state.kbps }, t))),
      h('label', { class: 'chk' }, h('input', { type: 'checkbox', checked: state.auto, onchange: (e) => { state.auto = e.target.checked; store.set('kn_auto', e.target.checked ? 'on' : 'off'); if (state.auto) autoPublishSoon(); else { clearTimeout(autoTimer); state.autoAt = 0; render(); } } }), ' Publish automatically when all files are ready'),
      null),
    drop,
    state.queue.length ? h('div', { class: 'card mt' },
      state.queue.map((q) => h('div', { class: 'item' },
        h('div', { class: 'cov', style: q.meta?.cover ? { backgroundImage: `url("${URL.createObjectURL(new Blob([q.meta.cover.bytes], { type: q.meta.cover.mime }))}")` } : {} }),
        h('div', { class: 'grow' },
          q.status === 'ready' ? h('div', { class: 'qedit' },
            h('input', { type: 'text', value: q.meta.title, placeholder: 'Song name', onchange: (e) => { q.meta.title = clean(e.target.value) || q.meta.title; e.target.value = q.meta.title; } }),
            h('input', { type: 'text', value: q.meta.artists.join(', '), placeholder: 'Artists, separated by commas', onchange: (e) => {
              const names = parseCredit(e.target.value, true);
              q.meta.artists = names.length ? names : ['Unknown Artist'];
              q.meta.artist = q.meta.artists[0]; q.meta.credit = q.meta.artists.join(', ');
              e.target.value = q.meta.credit;
            } }))
          : h('div', { class: 't' }, q.meta?.title || q.file.name),
          q.status === 'ready' ? null : h('div', { class: 'm' }, q.meta ? `${q.meta.credit}${q.meta.album ? ' · ' + q.meta.album : ''} · ${fmtDur(q.meta.durationSec)} · ${fmtSize((q.out?.blob || q.file).size)}` : fmtSize(q.file.size)),
          q.status === 'ready' ? h('div', { class: 'm' }, `${fmtDur(q.meta.durationSec)} · ${fmtSize((q.out?.blob || q.file).size)}`) : null,
          q.note ? h('div', { class: 'm' }, q.note) : null),
        q.status === 'ready' ? h('button', { class: 'btn', onclick: () => changeQueueCover(q) }, q.customCover ? 'Cover ✓' : 'Change cover') : null,
        q.status === 'dup' && q.named ? h('button', { class: 'btn sm', onclick: () => { q.status = 'ready'; q.note = ''; render(); } }, 'Upload anyway') : null,
        h('span', { class: `tag ${cls[q.status] || ''}` }, label[q.status]))),
      h('div', { class: 'row mt' },
        state.auto && state.autoAt && !state.publishing ? h('span', { class: 'm' }, 'Publishing automatically in a few seconds… ') : null,
        h('button', { class: 'btn primary', disabled: !ready || state.publishing || !signedIn(), onclick: publish },
          state.publishing ? 'Publishing…' : `Publish ${ready} song${ready === 1 ? '' : 's'}`),
        h('button', { class: 'btn', disabled: state.publishing, onclick: () => { state.queue = []; render(); } }, 'Clear'),
        !signedIn() ? h('span', { class: 'm' }, 'Connect your bucket first.') : null)) : null);
}

// Songs with no genre are looked up and saved in the background, one artist at a time.
function startSorting() {
  if (!signedIn()) return;
  autoSort({
    songs: () => state.songs,
    artistsOf,
    key: nameKey,
    save: async (mutate) => {
      state.songs = (await save({ mutate })).songs || state.songs;
      if (state.view === 'songs' && !$('#dlg').open && document.activeElement?.tagName !== 'INPUT') render();
    },
    show: (text) => { const el = $('#sorting'); if (el) { el.textContent = text; el.hidden = !text; } },
    busy: () => state.busy > 0 || state.publishing || !signedIn(),
  });
}

function viewSongs() {
  const q = state.filter.toLowerCase();
  const list = state.songs.filter((s) => !q || `${s.title} ${s.credit || ''} ${artistsOf(s).join(' ')} ${s.album}`.toLowerCase().includes(q));
  const search = h('input', { type: 'search', placeholder: 'Search songs, artists, albums', value: state.filter, oninput: (e) => { state.filter = e.target.value; render(); $('#main input[type=search]').focus(); } });
  return h('div', null,
    h('div', { class: 'row' }, h('h1', { class: 'grow' }, 'Songs'),
      duplicateGroups(state.songs).length ? h('button', { class: 'btn danger', disabled: !signedIn(), onclick: duplicatesDialog }, `Remove duplicates (${duplicateGroups(state.songs).reduce((n, g) => n + g.length - 1, 0)})`) : null,
      h('button', { class: 'btn', disabled: !signedIn(), onclick: () => { forgetTried(); startSorting(); } }, 'Sort again')), search,
    h('div', { class: 'card mt' },
      list.length ? list.map((s) => h('div', { class: 'item' },
        h('div', { class: 'cov', style: coverStyle(s.cover) }),
        h('button', { class: 'btn play', title: 'Play', onclick: () => playSong(s, list) }, '▶'),
        h('div', { class: 'grow' }, h('div', { class: 't' }, s.title), h('div', { class: 'm' }, `${s.credit || s.artist}${s.album ? ' · ' + s.album : ''} · ${fmtDur(s.durationSec)} · ${fmtSize(s.size)}`),
          h('div', { class: 'm' }, `Added ${fmtDate(s.addedAt)}${s.addedBy ? ' by ' + s.addedBy : ''}${s.year ? ' · Released ' + s.year : ''}${songGenre(s) ? ' · ' + songGenre(s) : ''}`)),
        h('button', { class: 'btn', disabled: !signedIn(), onclick: () => editDialog(s) }, 'Edit'),
        h('button', { class: 'btn danger', disabled: !signedIn(), onclick: () => removeSong(s) }, 'Delete')))
        : h('div', { class: 'm' }, 'No songs yet.')));
}

const imageRefs = (db, except) => new Set([...db.songs.map((x) => x.cover), ...Object.entries(db.artistImages || {}).filter(([k]) => k !== except).map(([, v]) => v)].filter(Boolean));

async function setArtistPicture(a, remove = false) {
  const key = nameKey(a.name);
  let bytes = null;
  if (!remove) {
    const f = await pickImage();
    if (!f) return;
    try { bytes = await shrinkImage(f); } catch { toast('Could not read that picture'); return; }
  }
  try {
    const add = [];
    let path = null;
    if (bytes) {
      path = `covers/${hex(await crypto.subtle.digest('SHA-1', bytes)).slice(0, 20)}.jpg`;
      add.push({ key: path, body: new Blob([bytes], { type: 'image/jpeg' }), type: 'image/jpeg' });
    }
    const old = state.images[key];
    const db = await save({
      add,
      mutate: (j) => { j.artistImages = j.artistImages || {}; if (path) j.artistImages[key] = path; else delete j.artistImages[key]; return j; },
    });
    if (old && old !== path && !imageRefs(db).has(old)) { await s3('DELETE', old); refreshUsageSoon(); }
    toast(remove ? 'Picture removed' : 'Picture saved');
    render();
  } catch (e) { toast(e.message); }
}

async function findPicturesDialog(only) {
  const dlg = $('#dlg');
  const groups = new Map();
  for (const s of state.songs) for (const n of artistsOf(s)) if (!groups.has(nameKey(n))) groups.set(nameKey(n), n);
  const todo = only ? [[nameKey(only), only]] : [...groups.entries()].filter(([k]) => !state.images[k]);
  if (!todo.length) { toast('Every artist already has a picture'); return; }
  if (only && !groups.size) return;
  const list = h('div', { class: 'finds' });
  const status = h('div', { class: 'm mt' }, 'Looking…');
  const apply = h('button', { class: 'btn primary', disabled: true }, 'Save ticked pictures');
  const found = [];
  let cancelled = false;
  dlg.replaceChildren(h('h2', null, 'Find artist pictures'), list, status,
    h('div', { class: 'row mt' }, apply, h('button', { class: 'btn', onclick: () => { cancelled = true; dlg.close(); } }, 'Close')));
  dlg.showModal();
  dlg.addEventListener('close', () => { cancelled = true; }, { once: true });
  apply.onclick = async () => {
    const chosen = found.filter((f) => f.box.checked);
    if (!chosen.length) return;
    apply.disabled = true; status.textContent = 'Saving…';
    const add = [], map = {};
    let failed = 0;
    for (const f of chosen) {
      try {
        const bytes = await shrinkImage(await fetchImage(f.r.url));
        const path = `covers/${hex(await crypto.subtle.digest('SHA-1', bytes)).slice(0, 20)}.jpg`;
        add.push({ key: path, body: new Blob([bytes], { type: 'image/jpeg' }), type: 'image/jpeg' });
        map[f.key] = path;
      } catch { failed++; }
    }
    try {
      const olds = [];
      if (Object.keys(map).length) {
        const db = await save({ add, mutate: (j) => { j.artistImages = j.artistImages || {}; for (const [k, v] of Object.entries(map)) if (only || !j.artistImages[k]) { if (j.artistImages[k] && j.artistImages[k] !== v) olds.push(j.artistImages[k]); j.artistImages[k] = v; } return j; } });
        for (const o of olds) if (!imageRefs(db).has(o)) { try { await s3('DELETE', o); } catch {} }
      }
      dlg.close();
      toast(`${Object.keys(map).length} picture${Object.keys(map).length === 1 ? '' : 's'} saved${failed ? `, ${failed} could not be downloaded` : ''}`);
      render();
    } catch (e) { status.textContent = e.message; apply.disabled = false; }
  };
  let missing = 0;
  for (let i = 0; i < todo.length && !cancelled; i++) {
    const [key, name] = todo[i];
    status.textContent = `Looking… ${i + 1} of ${todo.length}`;
    const r = await findArtistPicture(name, nameKey);
    if (!r) { missing++; continue; }
    const box = h('input', { type: 'checkbox', checked: r.sure });
    found.push({ key, r, box });
    list.append(h('label', { class: 'find' }, box, h('img', { src: r.url, referrerpolicy: 'no-referrer', alt: '' }),
      h('div', null, h('div', { class: 't' }, name), h('div', { class: 'm' }, `${r.source}: ${r.label}${r.sure ? '' : ' · not sure, check it'}`))));
    apply.disabled = false;
  }
  if (!cancelled) status.textContent = found.length ? `${found.length} found${missing ? `, ${missing} not found` : ''}. Untick any that look wrong.` : 'Nothing found. Set pictures yourself with Change picture.';
}

function viewApp() {
  const f = {
    min: h('input', { type: 'text', placeholder: 'e.g. 1.0.0.0.2', disabled: true }),
    msg: h('input', { type: 'text', placeholder: 'Optional message', disabled: true }),
  };
  const legacy = h('input', { type: 'checkbox', checked: true, disabled: true });
  const auto = h('input', { type: 'checkbox', disabled: true });
  let legacyWas = true;
  const save1 = h('button', { class: 'btn primary', disabled: true }, 'Save');
  const note = h('div', { class: 'm mt' }, signedIn() ? 'Loading…' : 'Connect your bucket first.');
  if (signedIn()) {
    s3('GET', 'app.json').then(async (r) => {
      const j = r.status === 404 ? {} : JSON.parse(await r.text());
      f.min.value = j.minVersion || ''; f.msg.value = j.message || '';
      legacyWas = j.legacy !== false; legacy.checked = legacyWas; legacy.disabled = false;
      auto.checked = j.auto === true; auto.disabled = false;
      for (const x of Object.values(f)) x.disabled = false;
      save1.disabled = false;
      note.textContent = j.minVersion ? `Versions older than ${j.minVersion} are switched off.` : 'All versions are allowed.';
    }).catch((e) => { note.textContent = e.message; });
  }
  save1.onclick = async () => {
    try {
      const v = f.min.value.trim();
      if (v && !/^\d+(\.\d+)*$/.test(v)) { toast('Type the version with numbers and dots, like 1.0.0.0.2'); return; }
      const body = { minVersion: v, message: clean(f.msg.value, 200), legacy: legacy.checked, auto: auto.checked };
      if (legacy.checked !== legacyWas || !legacy.checked) {
        // Version 1.0.0.0.1 and older read songs.json: empty it to cut them off, or copy the full list back to let them in.
        const lib = await readDb(); delete lib._etag;
        // The first app has no update check, so the notice is a single "song" it will list under K-night.
        const notice = { id: 'notice', title: body.message || 'Install the new K-night app to listen', artist: 'K-night', artists: ['K-night'], credit: 'K-night', album: '', durationSec: 0, size: 0, format: 'mp3', file: 'notice.mp3', cover: null, addedAt: Date.now() };
        const old = legacy.checked ? lib : { version: 1, songs: [notice], artistImages: {}, updatedAt: Date.now() };
        await s3('PUT', 'songs.json', { body: JSON.stringify(old), type: 'application/json', cache: 'no-cache' });
        legacyWas = legacy.checked;
      }
      await s3('PUT', 'app.json', { body: JSON.stringify(body), type: 'application/json', cache: 'no-cache' });
      note.textContent = body.minVersion ? `Versions older than ${body.minVersion} are switched off.` : 'All versions are allowed.';
      toast('Saved');
    } catch (e) { toast(e.message); }
  };
  return h('div', null,
    h('h1', null, 'App updates'),
    h('div', { class: 'card' },
      h('label', null, 'Lowest version allowed'), f.min,
      h('label', null, 'Message'), f.msg,
      h('label', { class: 'chk mt' }, auto, ' When I release a new app version, switch off the older ones automatically'),
      h('label', { class: 'chk mt' }, legacy, ' Let version 1.0.0.0.1 (the first app) play the music'),
      h('div', { class: 'row mt' }, save1), note),
    h('div', { class: 'm mt' }, 'Type the version like it shows in the app, for example 1.0.0.0.2. Older apps lose the music (Music and Downloads tabs show "Update needed") but still work as a media player. Leave it empty to allow everyone. With the first tick box on, every new release raises this number by itself; turn it off and releases leave it alone. The second tick box is for the first app, which has no update check: untick it and that app sees one notice song with your message instead of the music; tick it again to give them back.'));
}

function viewArtists() {
  const groups = new Map();
  for (const s of state.songs) {
    for (const name of artistsOf(s)) {
      const k = nameKey(name);
      if (!groups.has(k)) groups.set(k, { name, songs: [] });
      groups.get(k).songs.push(s);
    }
  }
  const arr = [...groups.values()].sort((a, b) => a.name.localeCompare(b.name));
  return h('div', null,
    h('h1', null, 'Artists'),
    h('div', { class: 'grid' }, arr.map((a) => {
      const own = state.images[nameKey(a.name)];
      return h('div', { class: 'artist' },
        h('div', { class: 'cov lg', title: 'Change picture', style: coverStyle(own || a.songs.find((s) => s.cover)?.cover), onclick: () => signedIn() && setArtistPicture(a) }),
        h('div', { class: 't clickable', onclick: () => { state.filter = a.name; setView('songs'); } }, a.name),
        h('div', { class: 'm' }, `${a.songs.length} song${a.songs.length === 1 ? '' : 's'}`),
        h('div', { class: 'row mt' },
          h('button', { class: 'btn sm', disabled: !signedIn(), onclick: () => setArtistPicture(a) }, 'Change picture'),
          h('button', { class: 'btn sm', disabled: !signedIn(), title: 'Look for this artist\'s picture online', onclick: () => findPicturesDialog(a.name) }, 'Find'),
          own ? h('button', { class: 'btn sm danger', disabled: !signedIn(), onclick: () => setArtistPicture(a, true) }, 'Remove') : null));
    })));
}

function editDialog(s) {
  const dlg = $('#dlg');
  const f = { title: h('input', { type: 'text', value: s.title }), artist: h('input', { type: 'text', value: s.credit || s.artist, placeholder: 'Artist, Other artist' }), album: h('input', { type: 'text', value: s.album || '' }),
    genre: h('select', null, h('option', { value: '' }, `Automatic${songGenre({ ...s, category: '' }) ? ' (' + songGenre({ ...s, category: '' }) + ')' : ''}`), ...GENRES.map((g) => h('option', { value: g, selected: g === s.category }, g))) };
  let newCover = null; // { bytes }
  const preview = h('div', { class: 'cov xl', style: coverStyle(s.cover) });
  dlg.replaceChildren(h('h2', null, 'Edit song'),
    h('div', { class: 'row' }, preview,
      h('div', null,
        h('button', { class: 'btn', onclick: async () => {
          const file = await pickImage();
          if (!file) return;
          try { newCover = await shrinkImage(file); preview.style.backgroundImage = `url("${URL.createObjectURL(new Blob([newCover], { type: 'image/jpeg' }))}")`; }
          catch { toast('Could not read that picture'); }
        } }, 'Choose thumbnail'),
        h('div', { class: 'm mt' }, `Added ${fmtDate(s.addedAt)}${s.year ? ' · Released ' + s.year : ''}`))),
    h('label', null, 'Title'), f.title, h('label', null, 'Artists (separate with commas)'), f.artist, h('label', null, 'Album'), f.album, h('label', null, 'Genre'), f.genre,
    h('div', { class: 'row mt' },
      h('button', { class: 'btn primary', onclick: async () => {
        try {
          const names = canonNames(parseCredit(f.artist.value, true), state.songs.filter((o) => o.id !== s.id));
          const v = { title: clean(f.title.value), artist: names[0], artists: names, credit: names.join(', '), album: clean(f.album.value), category: f.genre.value };
          if (!v.title) return;
          const add = [], remove = [];
          if (newCover) {
            const hash = hex(await crypto.subtle.digest('SHA-1', newCover)).slice(0, 20);
            v.cover = `covers/${hash}.jpg`;
            add.push({ key: v.cover, body: new Blob([newCover], { type: 'image/jpeg' }), type: 'image/jpeg' });
            if (s.cover && s.cover !== v.cover && !state.songs.some((o) => o.id !== s.id && o.cover === s.cover) && !Object.values(state.images).includes(s.cover)) remove.push(s.cover);
          }
          await save({ add, remove, mutate: (j) => { const x = j.songs.find((o) => o.id === s.id); if (x) { const picked = v.category !== (x.category || ''); Object.assign(x, v); if (!v.category) { delete x.category; delete x.catBy; } else if (picked) x.catBy = 'admin'; } return j; } });
          dlg.close(); toast('Saved'); render();
        } catch (e) { toast(e.message); }
      } }, 'Save'),
      h('button', { class: 'btn', onclick: () => dlg.close() }, 'Cancel')));
  dlg.showModal();
}

// ------------------------------------------------------------------ player (bottom bar, like Spotify)
const audio = new Audio();
const player = { list: [], index: -1, shuffle: false, repeat: false };
function playSong(song, list) {
  player.list = list.slice();
  player.index = player.list.findIndex((x) => x.id === song.id);
  loadCurrent();
}
function loadCurrent() {
  const s = player.list[player.index];
  if (!s) return;
  audio.src = pub(s.file);
  audio.play().catch(() => toast('Could not play this song'));
  renderBar();
}
function step(d) {
  if (!player.list.length) return;
  player.index = player.shuffle ? Math.floor(Math.random() * player.list.length) : (player.index + d + player.list.length) % player.list.length;
  loadCurrent();
}
audio.addEventListener('ended', () => navigator.serviceWorker?.controller?.postMessage({ keep: audio.src }));
audio.addEventListener('ended', () => { if (player.repeat) { audio.currentTime = 0; audio.play(); } else step(1); });
audio.addEventListener('play', renderBar);
audio.addEventListener('pause', renderBar);
audio.addEventListener('timeupdate', () => {
  const seek = $('#seek'); if (!seek || seek.dataset.drag) return;
  seek.value = audio.duration ? (audio.currentTime / audio.duration) * 1000 : 0;
  $('#tcur').textContent = fmtDur(audio.currentTime || 0);
  $('#tdur').textContent = fmtDur(audio.duration || 0);
});

function renderBar() {
  const bar = $('#player');
  const s = player.list[player.index];
  if (!s) { bar.hidden = true; return; }
  bar.hidden = false;
  document.body.classList.add('has-player');
  const ico = (t) => h('span', { class: 'ico' }, t);
  bar.replaceChildren(
    h('div', { class: 'np' },
      h('div', { class: 'cov lg2', style: coverStyle(s.cover) }),
      h('div', { class: 'grow' }, h('div', { class: 't' }, s.title), h('div', { class: 'm' }, s.credit || s.artist))),
    h('div', { class: 'mid' },
      h('div', { class: 'ctl' },
        h('button', { class: `pb${player.shuffle ? ' on' : ''}`, title: 'Shuffle', onclick: () => { player.shuffle = !player.shuffle; renderBar(); } }, ico('⤮')),
        h('button', { class: 'pb', title: 'Previous', onclick: () => step(-1) }, ico('⏮')),
        h('button', { class: 'pb big', title: audio.paused ? 'Play' : 'Pause', onclick: () => (audio.paused ? audio.play() : audio.pause()) }, ico(audio.paused ? '▶' : '⏸')),
        h('button', { class: 'pb', title: 'Next', onclick: () => step(1) }, ico('⏭')),
        h('button', { class: `pb${player.repeat ? ' on' : ''}`, title: 'Repeat', onclick: () => { player.repeat = !player.repeat; renderBar(); } }, ico('⟲'))),
      h('div', { class: 'seekrow' },
        h('span', { class: 'm', id: 'tcur' }, fmtDur(audio.currentTime || 0)),
        h('input', { type: 'range', id: 'seek', min: 0, max: 1000, value: audio.duration ? (audio.currentTime / audio.duration) * 1000 : 0,
          oninput: (e) => { e.target.dataset.drag = '1'; $('#tcur').textContent = fmtDur((e.target.value / 1000) * (audio.duration || 0)); },
          onchange: (e) => { if (audio.duration) audio.currentTime = (e.target.value / 1000) * audio.duration; delete e.target.dataset.drag; } }),
        h('span', { class: 'm', id: 'tdur' }, fmtDur(audio.duration || s.durationSec || 0)))),
    h('div', { class: 'vol' }, ico('🔊'),
      h('input', { type: 'range', min: 0, max: 100, value: Math.round(audio.volume * 100), oninput: (e) => { audio.volume = e.target.value / 100; } })));
}

async function removeSong(s) {
  if (!confirm(`Delete "${s.title}"? It disappears from the app within 30 seconds.`)) return;
  try {
    const keepCover = s.cover && (state.songs.some((o) => o.id !== s.id && o.cover === s.cover) || Object.values(state.images).includes(s.cover));
    await save({
      remove: [s.file, ...(s.cover && !keepCover ? [s.cover] : [])],
      mutate: (j) => { j.songs = j.songs.filter((o) => o.id !== s.id); return j; },
    });
    toast('Deleted'); render();
  } catch (e) { toast(e.message); }
}

// ------------------------------------------------------------------ shell
function setView(v) { state.view = v; render(); }

function render() {
  document.querySelectorAll('#nav button').forEach((b) => b.classList.toggle('on', b.dataset.v === state.view));
  const acct = $('#acct');
  acct.textContent = signedIn() ? 'Disconnect' : 'Connect';
  renderUsage();
  const wl = $('#welcome');
  wl.textContent = !signedIn() ? '' : state.cfg.name ? `Welcome, admin ${state.cfg.name}` : 'Add your name';
  wl.onclick = signedIn() && !state.cfg.name ? loginDialog : null;
  wl.style.cursor = wl.onclick ? 'pointer' : '';
  acct.onclick = () => { if (signedIn()) { state.used = null; renderUsage(); state.cfg = {}; store.set('kn_r2', ''); state.songs = []; render(); } else loginDialog(); };
  const view = { upload: viewUpload, songs: viewSongs, artists: viewArtists, app: viewApp }[state.view]();
  const keep = document.activeElement?.type === 'search' ? document.activeElement.selectionStart : null;
  $('#main').replaceChildren(...[
    !signedIn() ? h('div', { class: 'card' }, 'Not connected. ', h('a', { href: '#', onclick: (e) => { e.preventDefault(); loginDialog(); } }, 'Connect your R2 bucket'), ' to upload, edit or delete songs.') : null,
    view].filter(Boolean));
  if (keep != null) { const i = $('#main input[type=search]'); i?.focus(); i?.setSelectionRange(keep, keep); }
}

document.querySelectorAll('#nav button').forEach((b) => b.addEventListener('click', () => setView(b.dataset.v)));
window.addEventListener('beforeunload', (e) => { if (state.publishing) e.preventDefault(); });
await loadSongs();
render();

// Pick up changes other admins made while this tab was in the background.
let lastFocusLoad = 0;
window.addEventListener('focus', async () => {
  // Not while you are typing on the App updates page, and at most every 30 seconds.
  if (!signedIn() || state.view === 'app' || state.publishing || state.queue.length || $('#dlg')?.open) return;
  if (Date.now() - lastFocusLoad < 30000) return;
  lastFocusLoad = Date.now();
  await loadSongs();
  render();
});
