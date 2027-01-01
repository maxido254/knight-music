'use strict';
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const audio = $('#a');

// ------------------------------------------------------------------ icons
const P = {
  home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z',
  search: 'M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z',
  library: 'M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-1 9H9V9h10v2zm-4 4H9v-2h6v2zm4-8H9V5h10v2z',
  play: 'M8 5v14l11-7z',
  pause: 'M6 19h4V5H6v14zm8-14v14h4V5h-4z',
  next: 'M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z',
  prev: 'M6 6h2v12H6zm3.5 6l8.5 6V6z',
  shuffle: 'M10.59 9.17L5.41 4 4 5.41l5.17 5.17 1.42-1.41zM14.5 4l2.04 2.04L4 18.59 5.41 20 17.96 7.46 20 9.5V4h-5.5zm.33 9.41l-1.41 1.41 3.13 3.13L14.5 20H20v-5.5l-2.04 2.04-3.13-3.13z',
  repeat: 'M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4z',
  volume: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
  mute: 'M16.5 12c0-1.77-1.02-3.29-2.5-4.03v2.21l2.45 2.45c.03-.2.05-.41.05-.63zm2.5 0c0 .94-.2 1.82-.54 2.64l1.51 1.51C20.63 14.91 21 13.5 21 12c0-4.28-2.99-7.86-7-8.77v2.06c2.89.86 5 3.54 5 6.71zM4.27 3L3 4.27 7.73 9H3v6h4l5 5v-6.73l4.25 4.25c-.67.52-1.42.93-2.25 1.18v2.06c1.38-.31 2.63-.95 3.69-1.81L19.73 21 21 19.73l-9-9L4.27 3zM12 4L9.91 6.09 12 8.18V4z',
  heart: 'M16.5 3c-1.74 0-3.41.81-4.5 2.09C10.91 3.81 9.24 3 7.5 3 4.42 3 2 5.42 2 8.5c0 3.78 3.4 6.86 8.55 11.54L12 21.35l1.45-1.32C18.6 15.36 22 12.28 22 8.5 22 5.42 19.58 3 16.5 3zm-4.4 15.55l-.1.1-.1-.1C7.14 14.24 4 11.39 4 8.5 4 6.5 5.5 5 7.5 5c1.54 0 3.04.99 3.57 2.36h1.87C13.46 5.99 14.96 5 16.5 5c2 0 3.5 1.5 3.5 3.5 0 2.89-3.14 5.74-7.9 10.05z',
  heartOn: 'M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z',
  back: 'M15.41 7.41L14 6l-6 6 6 6 1.41-1.41L10.83 12z',
  fwd: 'M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  gear: 'M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58c.18-.14.23-.41.12-.61l-1.92-3.32c-.12-.22-.37-.29-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54c-.04-.24-.24-.41-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58c-.18.14-.23.41-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z',
  queue: 'M15 6H3v2h12V6zm0 4H3v2h12v-2zM3 16h8v-2H3v2zM17 6v8.18c-.31-.11-.65-.18-1-.18-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3V8h3V6h-5z',
};
const svg = (n, extra = '') => `<svg viewBox="0 0 24 24" ${extra}><path d="${P[n]}"/></svg>`;

// ------------------------------------------------------------------ state
const store = {
  get(k, d) { try { const v = localStorage.getItem('kn.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { try { localStorage.setItem('kn.' + k, JSON.stringify(v)); } catch {} },
};
const S = {
  url: store.get('url', ''), songs: [], byId: new Map(), artists: [], images: {}, offline: false, rawText: '',
  liked: new Set(store.get('liked', [])), recent: store.get('recent', []),
  view: { name: 'home' }, back: [], fwd: [],
  queue: [], order: [], pos: -1, cur: null,
  shuffle: store.get('shuffle', false), repeat: store.get('repeat', 0), panel: store.get('panel', true),
  libFilter: 'Artists', libText: '', sort: 'new',
};

// ------------------------------------------------------------------ helpers
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const norm = (s) => String(s || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
const fmt = (t) => { t = Math.max(0, Math.floor(t || 0)); return Math.floor(t / 60) + ':' + String(t % 60).padStart(2, '0'); };
const U = (p) => S.url.replace(/\/+$/, '') + '/' + String(p).split('/').map(encodeURIComponent).join('/');
const hue = (s) => { let h = 0; for (const c of String(s)) h = (h * 31 + c.charCodeAt(0)) % 360; return h; };
const fallbackBg = (s) => `linear-gradient(135deg,hsl(${hue(s)} 55% 38%),hsl(${(hue(s) + 40) % 360} 60% 22%))`;
const toast = (t) => { const e = $('#toast'); e.textContent = t; e.classList.add('show'); clearTimeout(toast.t); toast.t = setTimeout(() => e.classList.remove('show'), 2600); };

function artHtml(kind, key, label, cls = '') {
  // A picture when there is one; otherwise a coloured tile with the first letter.
  const src = kind === 'song' ? key.cover && U(key.cover) : key && U(key);
  const letter = esc((label || '?').trim().charAt(0).toUpperCase());
  const bg = src ? `background-image:url('${src.replace(/'/g, '%27')}'),${fallbackBg(label)}` : `background:${fallbackBg(label)}`;
  return `<div class="art ${cls}" style="${bg}">${src ? '' : letter}</div>`;
}
const songArt = (s, cls = '') => artHtml('song', s, s.title, cls);
const artistArt = (name, cls = 'circle') => artHtml('artist', S.images[name], name, cls);

// ------------------------------------------------------------------ library
function parse(text) {
  const j = JSON.parse(text);
  const arr = j.songs || [];
  const seen = new Set();
  S.songs = [];
  for (const s of arr) {
    if (!s.id || seen.has(s.id) || s.id === 'notice') continue;
    seen.add(s.id);
    const artists = Array.isArray(s.artists) && s.artists.length ? s.artists : [s.artist || 'Unknown'];
    S.songs.push({
      id: s.id, title: s.title || 'Untitled', artists, credit: artists.join(', '), album: s.album || '',
      dur: Number(s.durationSec) || 0, file: s.file, cover: s.cover || '', added: Number(s.addedAt) || 0,
      genre: s.category || s.genre || '',
    });
  }
  S.images = j.artistImages || {};
  S.byId = new Map(S.songs.map((s) => [s.id, s]));
  const map = new Map();
  for (const s of S.songs) for (const a of s.artists) { (map.get(a) || map.set(a, []).get(a)).push(s); }
  S.artists = [...map.entries()].map(([name, songs]) => ({ name, songs })).sort((a, b) => b.songs.length - a.songs.length || a.name.localeCompare(b.name));
  S.artistMap = map;
}

async function load(silent) {
  const r = await window.knight.library(S.url);
  if (silent && r.text === S.rawText) return;
  S.rawText = r.text; S.offline = r.offline;
  parse(r.text);
  $('#offline').hidden = !S.offline;
  renderLibrary();
  if (!silent || ['home', 'songs', 'artists', 'liked'].includes(S.view.name)) renderView(true);
}

// ------------------------------------------------------------------ navigation
function go(view, push = true) {
  if (push && S.view) { S.back.push(S.view); S.fwd = []; }
  S.view = view;
  renderView(); renderLibrary(); syncNav();
  $('#main').scrollTop = 0;
}
function syncNav() {
  $('#back').disabled = !S.back.length; $('#fwd').disabled = !S.fwd.length;
  $$('.nav').forEach((n) => n.classList.toggle('on', n.dataset.go === S.view.name));
}
$('#back').onclick = () => { if (S.back.length) { S.fwd.push(S.view); go(S.back.pop(), false); } };
$('#fwd').onclick = () => { if (S.fwd.length) { S.back.push(S.view); go(S.fwd.pop(), false); } };
$$('.nav').forEach((n) => n.onclick = () => { if (n.dataset.go === 'search') $('#q').focus(); go({ name: n.dataset.go }); });

// ------------------------------------------------------------------ playback
function context(list) { return list.slice(); }

function play(song, list) {
  if (list) {
    S.queue = context(list);
    buildOrder(song);
  } else if (!S.queue.length) { S.queue = [song]; buildOrder(song); }
  S.cur = song;
  S.pos = S.order.findIndex((i) => S.queue[i].id === song.id);
  if (S.pos < 0) { S.queue.push(song); buildOrder(song); S.pos = S.order.findIndex((i) => S.queue[i].id === song.id); }
  audio.src = U(song.file);
  audio.play().catch(() => {});
  S.recent = [song.id, ...S.recent.filter((x) => x !== song.id)].slice(0, 60);
  store.set('recent', S.recent);
  store.set('last', song.id);
  afterChange();
}
function buildOrder(first) {
  const idx = S.queue.map((_, i) => i);
  if (S.shuffle) {
    for (let i = idx.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [idx[i], idx[j]] = [idx[j], idx[i]]; }
    const at = idx.findIndex((i) => S.queue[i].id === (first || S.cur || {}).id);
    if (at > 0) { const [x] = idx.splice(at, 1); idx.unshift(x); }
  }
  S.order = idx;
}
function step(d, auto) {
  if (!S.queue.length) return;
  if (auto && S.repeat === 2) { audio.currentTime = 0; audio.play(); return; }
  let p = S.pos + d;
  if (p >= S.order.length) { if (S.repeat === 1 || !auto) { if (S.shuffle) buildOrder(); p = 0; } else { audio.pause(); return; } }
  if (p < 0) p = S.order.length - 1;
  const s = S.queue[S.order[p]];
  S.pos = p; S.cur = s;
  audio.src = U(s.file); audio.play().catch(() => {});
  S.recent = [s.id, ...S.recent.filter((x) => x !== s.id)].slice(0, 60); store.set('recent', S.recent); store.set('last', s.id);
  afterChange();
}
function toggle() {
  if (!S.cur) { if (S.songs.length) play(S.songs[0], S.songs); return; }
  if (!audio.src) { audio.src = U(S.cur.file); }
  audio.paused ? audio.play().catch(() => {}) : audio.pause();
}
function playAll(list, shuffle) {
  if (!list.length) return;
  S.shuffle = !!shuffle; store.set('shuffle', S.shuffle);
  play(list[shuffle ? Math.floor(Math.random() * list.length) : 0], list);
}
audio.addEventListener('ended', () => step(1, true));
audio.addEventListener('error', () => { if (S.cur) { toast('Could not play “' + S.cur.title + '”'); setTimeout(() => step(1, true), 900); } });
audio.addEventListener('play', syncPlay);
audio.addEventListener('pause', syncPlay);
audio.addEventListener('timeupdate', () => {
  const d = audio.duration || (S.cur && S.cur.dur) || 0;
  $('#t0').textContent = fmt(audio.currentTime);
  $('#t1').textContent = fmt(d);
  if (!seeking) { const v = d ? (audio.currentTime / d) * 1000 : 0; $('#seek').value = v; paint($('#seek')); }
  if (Math.floor(audio.currentTime) % 5 === 0) store.set('pos', audio.currentTime);
});
let seeking = false;
$('#seek').addEventListener('input', (e) => { seeking = true; paint(e.target); const d = audio.duration || 0; $('#t0').textContent = fmt((e.target.value / 1000) * d); });
$('#seek').addEventListener('change', (e) => { const d = audio.duration || 0; if (d) audio.currentTime = (e.target.value / 1000) * d; seeking = false; });
function paint(el) { el.style.setProperty('--p', ((el.value - el.min) / (el.max - el.min)) * 100 + '%'); }

function syncPlay() {
  $('#toggle').innerHTML = svg(audio.paused ? 'play' : 'pause');
  $$('.row.playing').forEach((r) => r.classList.toggle('live', !audio.paused));
  if ('mediaSession' in navigator) navigator.mediaSession.playbackState = audio.paused ? 'paused' : 'playing';
}

function afterChange() {
  const s = S.cur;
  document.title = s ? `${s.title} · ${s.credit}` : 'K-night Music';
  renderBar(); renderNow(); syncPlay(); markPlaying(); glow(s);
  if (s && 'mediaSession' in navigator) {
    navigator.mediaSession.metadata = new MediaMetadata({ title: s.title, artist: s.credit, album: s.album, artwork: s.cover ? [{ src: U(s.cover) }] : [] });
  }
}
function markPlaying() {
  $$('[data-id]').forEach((e) => { const on = S.cur && e.dataset.id === S.cur.id; e.classList.toggle('playing', !!on); e.classList.toggle('live', !!on && !audio.paused); });
}

// Colours of the current cover tint the page, so every song has its own mood.
const tints = new Map();
async function glow(s) {
  let c = '#5b2a9c';
  if (s && s.cover) {
    if (tints.has(s.cover)) c = tints.get(s.cover);
    else try {
      const data = await window.knight.picture(U(s.cover));
      c = await dominant(data); tints.set(s.cover, c);
    } catch { c = `hsl(${hue(s.title)} 55% 32%)`; }
  } else if (s) c = `hsl(${hue(s.title)} 55% 32%)`;
  if (!S.cur || S.cur === s) document.documentElement.style.setProperty('--glow', c);
}
function dominant(src) {
  return new Promise((res, rej) => {
    const im = new Image();
    im.onload = () => {
      const c = document.createElement('canvas'); c.width = c.height = 24;
      const x = c.getContext('2d'); x.drawImage(im, 0, 0, 24, 24);
      const d = x.getImageData(0, 0, 24, 24).data; let r = 0, g = 0, b = 0, w = 0;
      for (let i = 0; i < d.length; i += 4) {
        const max = Math.max(d[i], d[i + 1], d[i + 2]), min = Math.min(d[i], d[i + 1], d[i + 2]);
        const k = (max - min) / 255 + 0.08;          // colourful pixels count more than grey ones
        r += d[i] * k; g += d[i + 1] * k; b += d[i + 2] * k; w += k;
      }
      r /= w; g /= w; b /= w;
      const m = Math.max(r, g, b) || 1, f = Math.min(1, 150 / m);   // never too bright behind white text
      res(`rgb(${Math.round(r * f)},${Math.round(g * f)},${Math.round(b * f)})`);
    };
    im.onerror = rej; im.src = src;
  });
}

// ------------------------------------------------------------------ bottom bar and side panel
function renderBar() {
  const s = S.cur;
  $('#barNow').innerHTML = s ? `${songArt(s)}<div class="t"><b title="${esc(s.title)}">${esc(s.title)}</b><a data-artist="${esc(s.artists[0])}">${esc(s.credit)}</a></div>
    <button class="ic ${S.liked.has(s.id) ? 'on' : ''}" data-like="${s.id}" title="Like (L)">${svg(S.liked.has(s.id) ? 'heartOn' : 'heart')}</button>` : '';
  $('#shuffle').classList.toggle('on', S.shuffle);
  $('#repeat').classList.toggle('on', S.repeat > 0);
  $('#repeat').innerHTML = svg('repeat') + (S.repeat === 2 ? '<b style="position:absolute;font-size:9px;top:13px;left:0;right:0;text-align:center;color:var(--purple2)">1</b>' : '');
  $('#panel').classList.toggle('on', S.panel);
}
function renderNow() {
  const el = $('#now'); $('#app').classList.toggle('withnow', S.panel);
  if (!S.panel) return;
  const s = S.cur;
  if (!s) { el.innerHTML = `<div class="inner"><div class="head2">Now playing</div><div class="glowbox"><b>Nothing playing yet.</b><br>Pick any song and it shows up here, with what plays next.</div></div>`; return; }
  const next = []; for (let i = 1; i <= 8 && S.pos + i < S.order.length; i++) next.push(S.queue[S.order[S.pos + i]]);
  el.innerHTML = `<div class="inner"><div class="head2">Now playing<span style="color:var(--mute);font-weight:600;font-size:12px">${esc(s.genre)}</span></div>
    ${songArt(s, 'cover')}
    <h3>${esc(s.title)}</h3>
    <div class="by">${s.artists.map((a) => `<a data-artist="${esc(a)}">${esc(a)}</a>`).join(', ')}</div>
    ${s.album ? `<div class="glowbox"><b>Album</b><br>${esc(s.album)}</div>` : ''}
    ${next.length ? `<div class="nextup"><h4>Next in queue</h4>${next.map((n) => `<div class="lib" data-play="${n.id}" data-id="${n.id}">${songArt(n)}<div class="t"><b>${esc(n.title)}</b><span>${esc(n.credit)}</span></div></div>`).join('')}</div>` : ''}</div>`;
}

// ------------------------------------------------------------------ views
const greeting = () => { const h = new Date().getHours(); return h < 5 ? 'Still up?' : h < 12 ? 'Good morning' : h < 18 ? 'Good afternoon' : 'Good evening'; };
const newest = () => S.songs.slice().sort((a, b) => b.added - a.added);
const recentSongs = () => S.recent.map((id) => S.byId.get(id)).filter(Boolean);
const likedSongs = () => newest().filter((s) => S.liked.has(s.id));

const playBtn = (cls = '') => `<button class="go ${cls}" tabindex="-1">${svg('play')}</button>`;
function card(kind, title, sub, artHtmlStr, attr, circle) {
  return `<div class="card" ${attr}><div class="cv ${circle ? 'circle' : ''}">${artHtmlStr}${playBtn()}</div><b>${esc(title)}</b><span>${esc(sub)}</span></div>`;
}
const songCard = (s, list) => card('song', s.title, s.credit, songArt(s), `data-play="${s.id}" data-list="${list}" data-id="${s.id}"`);
const artistCard = (a) => card('artist', a.name, `${a.songs.length} song${a.songs.length === 1 ? '' : 's'}`, artistArt(a.name), `data-artist="${esc(a.name)}" data-playartist="1"`, true);
const shelf = (title, inner, more) => `<div class="shelfhead"><h2>${esc(title)}</h2>${more ? `<a ${more}>Show all</a>` : ''}</div><div class="shelf">${inner}</div>`;

function listHtml(songs, opts = {}) {
  if (!songs.length) return `<div class="empty">Nothing here yet.</div>`;
  return `<div class="head"><span style="text-align:center">#</span><span>Title</span><span class="al">Album</span><span class="ad">Added</span><span></span><span style="text-align:right">Time</span></div>` +
    songs.map((s, i) => `<div class="row" data-id="${s.id}" data-play="${s.id}" data-list="${opts.key || 'view'}">
      <div class="n"><span>${i + 1}</span><div class="eq"><s></s><s></s><s></s></div><i>${svg('play')}</i></div>
      <div class="ti">${songArt(s)}<div><b>${esc(s.title)}</b><span>${s.artists.map((a) => `<a data-artist="${esc(a)}">${esc(a)}</a>`).join(', ')}</span></div></div>
      <div class="al">${esc(s.album)}</div>
      <div class="ad">${s.added ? new Date(s.added).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) : ''}</div>
      <button class="lk ${S.liked.has(s.id) ? 'on' : ''}" data-like="${s.id}" title="Like">${svg(S.liked.has(s.id) ? 'heartOn' : 'heart')}</button>
      <div class="du">${fmt(s.dur)}</div></div>`).join('');
}

let viewList = [];   // the songs on screen, so a click plays them as the queue
function renderView(keepScroll) {
  const v = S.view, el = $('#view'), top = $('#main').scrollTop;
  let html = '';
  if (!S.songs.length) html = `<div class="spin">${S.url ? 'Loading your music…' : ''}</div>`;
  else if (v.name === 'home') html = home();
  else if (v.name === 'search') html = search();
  else if (v.name === 'songs') html = songsView();
  else if (v.name === 'artists') html = `<div class="hello" style="font-size:28px">Artists</div><div class="grid">${S.artists.map(artistCard).join('')}</div>`;
  else if (v.name === 'artist') html = artistView(v.artist);
  else if (v.name === 'liked') html = likedView();
  else if (v.name === 'genre') html = genreView(v.genre);
  el.innerHTML = html;
  markPlaying();
  if (keepScroll) $('#main').scrollTop = top;
}

function home() {
  const rec = recentSongs(), fresh = newest();
  const tiles = [{ liked: true }, ...(rec.length ? rec : fresh).slice(0, 7)];
  const genres = new Map(); S.songs.forEach((s) => s.genre && genres.set(s.genre, (genres.get(s.genre) || 0) + 1));
  const topGenres = [...genres.entries()].sort((a, b) => b[1] - a[1]).slice(0, 3).map((g) => g[0]);
  viewList = fresh;
  return `<div class="hello">${greeting()}</div>
  <div class="tiles">${tiles.map((t) => t.liked
    ? `<div class="tile" data-go="liked"><div class="art heart">${svg('heartOn', 'style="width:30px"')}</div><b>Liked songs</b>${playBtn('go')}</div>`
    : `<div class="tile" data-play="${t.id}" data-list="home" data-id="${t.id}">${songArt(t)}<b>${esc(t.title)}</b>${playBtn('go')}</div>`).join('')}</div>
  <div class="actions" style="margin-top:20px"><button class="pill" data-shuffleall>Shuffle everything</button><span style="color:var(--mute)">${S.songs.length} songs · ${S.artists.length} artists</span></div>
  ${rec.length ? shelf('Recently played', rec.slice(0, 14).map((s) => songCard(s, 'home')).join('')) : ''}
  ${shelf('Recently added', fresh.slice(0, 16).map((s) => songCard(s, 'home')).join(''), 'data-go="songs"')}
  ${shelf('Popular artists', S.artists.slice(0, 16).map(artistCard).join(''), 'data-go="artists"')}
  ${topGenres.map((g) => shelf(g, S.songs.filter((s) => s.genre === g).slice(0, 16).map((s) => songCard(s, 'genre:' + g)).join(''), `data-genre="${esc(g)}"`)).join('')}`;
}

function search() {
  const q = norm($('#q').value.trim());
  if (!q) {
    const genres = new Map(); S.songs.forEach((s) => s.genre && genres.set(s.genre, (genres.get(s.genre) || 0) + 1));
    viewList = [];
    return `<div class="hello" style="font-size:26px">Browse all</div><div class="grid">${[...genres.entries()].sort((a, b) => b[1] - a[1]).map(([g, n]) =>
      `<div class="card" data-genre="${esc(g)}" style="background:${fallbackBg(g)};min-height:120px"><b style="font-size:20px">${esc(g)}</b><span style="color:#fffc">${n} songs</span></div>`).join('') || '<div class="empty">Type in the box above to search.</div>'}</div>`;
  }
  const words = q.split(/\s+/);
  const score = (s) => { const t = norm(s.title), a = norm(s.credit + ' ' + s.album + ' ' + s.genre); if (!words.every((w) => t.includes(w) || a.includes(w))) return 0; return (t === q ? 100 : t.startsWith(q) ? 60 : t.includes(q) ? 40 : 10) + (norm(s.credit).includes(q) ? 20 : 0); };
  const songs = S.songs.map((s) => [score(s), s]).filter((x) => x[0]).sort((a, b) => b[0] - a[0]).map((x) => x[1]);
  const arts = S.artists.filter((a) => norm(a.name).includes(q)).slice(0, 10);
  viewList = songs;
  if (!songs.length && !arts.length) return `<div class="empty">No results for “${esc($('#q').value)}”.<br>Try a different spelling.</div>`;
  const best = arts.length && norm(arts[0].name) === q ? { a: arts[0] } : songs.length ? { s: songs[0] } : { a: arts[0] };
  const topCard = best.a
    ? `<div class="topcard" data-artist="${esc(best.a.name)}" data-playartist="1">${artistArt(best.a.name)}<b>${esc(best.a.name)}</b><span>Artist · ${best.a.songs.length} songs</span>${playBtn()}</div>`
    : `<div class="topcard" data-play="${best.s.id}" data-list="view" data-id="${best.s.id}">${songArt(best.s)}<b>${esc(best.s.title)}</b><span>Song · ${esc(best.s.credit)}</span>${playBtn()}</div>`;
  return `<div class="top"><div><div class="shelfhead" style="margin-top:0"><h2>Top result</h2></div>${topCard}</div>
    <div><div class="shelfhead" style="margin-top:0"><h2>Songs</h2></div>${listHtml(songs.slice(0, 6), { key: 'view' })}</div></div>
    ${arts.length ? shelf('Artists', arts.map(artistCard).join('')) : ''}
    ${songs.length > 6 ? `<div class="shelfhead"><h2>All songs</h2></div>${listHtml(songs.slice(0, 200), { key: 'view' })}` : ''}`;
}

function songsView() {
  const sorts = { new: (a, b) => b.added - a.added, title: (a, b) => a.title.localeCompare(b.title), artist: (a, b) => a.credit.localeCompare(b.credit) || a.title.localeCompare(b.title), time: (a, b) => b.dur - a.dur };
  const list = S.songs.slice().sort(sorts[S.sort]); viewList = list;
  return `<div class="hero"><div class="art big" style="background:linear-gradient(135deg,#9b4dff,#35146b)">${svg('library', 'style="width:90px;height:90px"')}</div><div><small>Library</small><h1>All songs</h1><p>${list.length} songs · ${S.artists.length} artists</p></div></div>
  <div class="actions"><button class="go xl" data-playview>${svg('play')}</button><button class="pill" data-shuffleview>Shuffle</button>
  <span class="sortbar">Sort by <select id="sort">${[['new', 'Recently added'], ['title', 'Title'], ['artist', 'Artist'], ['time', 'Longest']].map(([k, n]) => `<option value="${k}" ${S.sort === k ? 'selected' : ''}>${n}</option>`).join('')}</select></span></div>
  ${listHtml(list, { key: 'view' })}`;
}
function likedView() {
  const list = likedSongs(); viewList = list;
  return `<div class="hero"><div class="art big heart" style="font-size:0">${svg('heartOn', 'style="width:90px;height:90px"')}</div><div><small>Playlist</small><h1>Liked songs</h1><p>${list.length} songs</p></div></div>
  ${list.length ? `<div class="actions"><button class="go xl" data-playview>${svg('play')}</button><button class="pill" data-shuffleview>Shuffle</button></div>` : ''}
  ${list.length ? listHtml(list) : `<div class="empty">Tap the heart next to any song and it lands here.</div>`}`;
}
function artistView(name) {
  const songs = (S.artistMap.get(name) || []).slice().sort((a, b) => b.added - a.added); viewList = songs;
  const albums = new Set(songs.map((s) => s.album).filter(Boolean)).size;
  return `<div class="hero">${artistArt(name).replace('class="art circle"', 'class="art big circle"')}<div><small>Artist</small><h1>${esc(name)}</h1><p>${songs.length} song${songs.length === 1 ? '' : 's'}${albums ? ` · ${albums} album${albums === 1 ? '' : 's'}` : ''}</p></div></div>
  <div class="actions"><button class="go xl" data-playview>${svg('play')}</button><button class="pill" data-shuffleview>Shuffle</button></div>${listHtml(songs)}`;
}
function genreView(g) {
  const list = S.songs.filter((s) => s.genre === g).sort((a, b) => b.added - a.added); viewList = list;
  return `<div class="hero"><div class="art big" style="background:${fallbackBg(g)}">${esc(g.charAt(0))}</div><div><small>Genre</small><h1>${esc(g)}</h1><p>${list.length} songs</p></div></div>
  <div class="actions"><button class="go xl" data-playview>${svg('play')}</button><button class="pill" data-shuffleview>Shuffle</button></div>${listHtml(list)}`;
}

// ------------------------------------------------------------------ library list (left)
function renderLibrary() {
  const chips = ['Artists', 'Liked', 'Recent'];
  $('#libchips').innerHTML = chips.map((c) => `<button class="chip ${S.libFilter === c ? 'on' : ''}" data-chip="${c}">${c}</button>`).join('');
  let html = '';
  if (S.libFilter === 'Artists') html = S.artists.slice(0, 300).map((a) => `<div class="lib ${S.view.name === 'artist' && S.view.artist === a.name ? 'on' : ''}" data-artist="${esc(a.name)}">${artistArt(a.name)}<div class="t"><b>${esc(a.name)}</b><span>Artist · ${a.songs.length}</span></div></div>`).join('');
  else {
    const list = S.libFilter === 'Liked' ? likedSongs() : recentSongs();
    html = list.slice(0, 300).map((s) => `<div class="lib" data-play="${s.id}" data-list="${S.libFilter}" data-id="${s.id}">${songArt(s)}<div class="t"><b>${esc(s.title)}</b><span>${esc(s.credit)}</span></div></div>`).join('') ||
      `<div class="empty" style="padding:30px 10px;font-size:13px">${S.libFilter === 'Liked' ? 'No liked songs yet.' : 'Songs you play show up here.'}</div>`;
  }
  const keep = $('#libList').scrollTop;
  $('#libList').innerHTML = html; $('#libList').scrollTop = keep;
  markPlaying();
}

// ------------------------------------------------------------------ events
function listFor(key) {
  if (key === 'Liked') return likedSongs();
  if (key === 'Recent') return recentSongs();
  if (key === 'home') return newest();
  if (key && key.startsWith('genre:')) return S.songs.filter((s) => s.genre === key.slice(6)).sort((a, b) => b.added - a.added);
  return viewList;
}
function toggleLike(id) {
  S.liked.has(id) ? S.liked.delete(id) : S.liked.add(id);
  store.set('liked', [...S.liked]);
  $$(`[data-like="${id}"]`).forEach((b) => { const on = S.liked.has(id); b.classList.toggle('on', on); b.innerHTML = svg(on ? 'heartOn' : 'heart'); });
  if (S.libFilter === 'Liked') renderLibrary();
  if (S.view.name === 'liked') renderView(true);
}

document.addEventListener('click', (e) => {
  const t = e.target;
  const like = t.closest('[data-like]'); if (like) { e.stopPropagation(); return toggleLike(like.dataset.like); }
  const chip = t.closest('[data-chip]'); if (chip) { S.libFilter = chip.dataset.chip; return renderLibrary(); }
  const artistLink = t.closest('a[data-artist]'); if (artistLink) { e.stopPropagation(); return go({ name: 'artist', artist: artistLink.dataset.artist }); }
  const genre = t.closest('[data-genre]'); if (genre) return go({ name: 'genre', genre: genre.dataset.genre });
  if (t.closest('[data-shuffleall]')) return playAll(S.songs, true);
  if (t.closest('[data-playview]')) return playAll(viewList, false);
  if (t.closest('[data-shuffleview]')) return playAll(viewList, true);
  const pa = t.closest('[data-playartist]');
  if (pa && t.closest('.go')) { e.stopPropagation(); return playAll(S.artistMap.get(pa.dataset.artist) || [], false); }
  const nav = t.closest('[data-go]:not(.nav)'); if (nav) return go({ name: nav.dataset.go });
  const pl = t.closest('[data-play]');
  if (pl) {
    const s = S.byId.get(pl.dataset.play); if (!s) return;
    if (S.cur && S.cur.id === s.id && t.closest('.row')) return toggle();
    const key = pl.dataset.list;
    return play(s, pl.closest('#now') ? null : listFor(key));
  }
  const art = t.closest('[data-artist]'); if (art) return go({ name: 'artist', artist: art.dataset.artist });
});
document.addEventListener('dblclick', (e) => { const r = e.target.closest('.row[data-play]'); if (r) { const s = S.byId.get(r.dataset.play); if (s) play(s, listFor(r.dataset.list)); } });
document.addEventListener('change', (e) => { if (e.target.id === 'sort') { S.sort = e.target.value; renderView(true); } });

$('#toggle').onclick = toggle;
$('#next').onclick = () => step(1, false);
$('#prev').onclick = () => { if (audio.currentTime > 4) audio.currentTime = 0; else step(-1, false); };
$('#shuffle').onclick = () => { S.shuffle = !S.shuffle; store.set('shuffle', S.shuffle); if (S.queue.length) { buildOrder(S.cur); S.pos = S.order.findIndex((i) => S.queue[i].id === (S.cur || {}).id); } renderBar(); renderNow(); };
$('#repeat').onclick = () => { S.repeat = (S.repeat + 1) % 3; store.set('repeat', S.repeat); renderBar(); };
$('#panel').onclick = () => { S.panel = !S.panel; store.set('panel', S.panel); renderBar(); renderNow(); };
const setVol = (v) => { audio.volume = v / 100; $('#vol').value = v; paint($('#vol')); $('#mute').innerHTML = svg(v === 0 || audio.muted ? 'mute' : 'volume'); store.set('vol', v); };
$('#vol').oninput = (e) => { audio.muted = false; setVol(+e.target.value); };
$('#mute').onclick = () => { audio.muted = !audio.muted; $('#mute').innerHTML = svg(audio.muted ? 'mute' : 'volume'); };

let typing;
$('#q').addEventListener('input', () => { clearTimeout(typing); typing = setTimeout(() => { if (S.view.name !== 'search') go({ name: 'search' }); else renderView(); }, 140); });
$('#q').addEventListener('keydown', (e) => { if (e.key === 'Escape') { e.target.value = ''; e.target.blur(); if (S.view.name === 'search') renderView(); } });

document.addEventListener('keydown', (e) => {
  const typingNow = /INPUT|SELECT|TEXTAREA/.test((document.activeElement || {}).tagName) && document.activeElement.type !== 'range';
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k' || (e.key === '/' && !typingNow)) { e.preventDefault(); $('#q').focus(); $('#q').select(); return; }
  if (typingNow) return;
  const k = e.key;
  if (k === ' ') { e.preventDefault(); toggle(); }
  else if (e.ctrlKey && k === 'ArrowRight') step(1, false);
  else if (e.ctrlKey && k === 'ArrowLeft') $('#prev').click();
  else if (k === 'ArrowRight') audio.currentTime = Math.min((audio.duration || 0), audio.currentTime + 5);
  else if (k === 'ArrowLeft') audio.currentTime = Math.max(0, audio.currentTime - 5);
  else if (k === 'ArrowUp') { e.preventDefault(); setVol(Math.min(100, Math.round(audio.volume * 100) + 5)); }
  else if (k === 'ArrowDown') { e.preventDefault(); setVol(Math.max(0, Math.round(audio.volume * 100) - 5)); }
  else if (k.toLowerCase() === 'm') $('#mute').click();
  else if (k.toLowerCase() === 's') $('#shuffle').click();
  else if (k.toLowerCase() === 'l' && S.cur) toggleLike(S.cur.id);
});
if (window.knight && window.knight.onMedia) window.knight.onMedia((key) => { if (key === 'play') toggle(); else if (key === 'next') step(1, false); else $('#prev').click(); });
if ('mediaSession' in navigator) {
  navigator.mediaSession.setActionHandler('play', () => audio.play());
  navigator.mediaSession.setActionHandler('pause', () => audio.pause());
  navigator.mediaSession.setActionHandler('nexttrack', () => step(1, false));
  navigator.mediaSession.setActionHandler('previoustrack', () => $('#prev').click());
}

// ------------------------------------------------------------------ setup and settings
function showSetup(first) {
  $('#setup').hidden = false;
  $('#setupUrl').value = S.url; $('#setupErr').textContent = '';
  $('#setupText').innerHTML = first ? 'Paste your music address once. It looks like <code>https://pub-xxxx.r2.dev</code>.' : 'The address your music is stored at.';
  $('#setupCancel').hidden = first; $('#setupForget').hidden = first;
  setTimeout(() => $('#setupUrl').focus(), 50);
}
$('#setupGo').onclick = async () => {
  const v = $('#setupUrl').value.trim(); if (!v) { $('#setupErr').textContent = 'Type the music address first.'; return; }
  const was = S.url, btn = $('#setupGo'); btn.textContent = 'Connecting…'; btn.disabled = true;
  S.url = /^https?:\/\//.test(v) ? v : 'https://' + v;
  try { await load(); if (!S.songs.length) throw new Error('That address has no songs yet.'); store.set('url', S.url); $('#setup').hidden = true; go({ name: 'home' }, false); toast('Connected · ' + S.songs.length + ' songs'); }
  catch (e) { S.url = was; $('#setupErr').textContent = e.message; }
  btn.textContent = 'Connect'; btn.disabled = false;
};
$('#setupUrl').addEventListener('keydown', (e) => { if (e.key === 'Enter') $('#setupGo').click(); });
$('#setupCancel').onclick = () => { $('#setup').hidden = true; };
$('#setupForget').onclick = () => { audio.pause(); store.set('url', ''); S.url = ''; S.songs = []; S.cur = null; $('#setup').hidden = true; showSetup(true); renderBar(); renderNow(); };
$('#gear').onclick = () => showSetup(false);

// ------------------------------------------------------------------ start
(async function start() {
  $$('[data-i]').forEach((e) => e.innerHTML = svg(e.dataset.i));
  $('#back').innerHTML = svg('back'); $('#fwd').innerHTML = svg('fwd'); $('#gear').innerHTML = svg('gear');
  $('#findIcon').innerHTML = svg('search'); $('#shuffle').innerHTML = svg('shuffle');
  $('#prev').innerHTML = svg('prev'); $('#next').innerHTML = svg('next'); $('#toggle').innerHTML = svg('play');
  $('#panel').innerHTML = svg('queue');
  setVol(store.get('vol', 80));
  renderBar(); renderNow(); syncNav(); paint($('#seek'));
  if (!S.url) return showSetup(true);
  renderView();
  try { await load(); } catch (e) { toast(e.message); showSetup(false); $('#setupErr').textContent = e.message; return; }
  // Picks up where it stopped: the last song is ready, paused.
  const last = S.byId.get(store.get('last', ''));
  if (last) { S.queue = newest(); buildOrder(last); S.cur = last; S.pos = S.order.findIndex((i) => S.queue[i].id === last.id); audio.src = U(last.file); audio.currentTime = store.get('pos', 0) || 0; afterChange(); }
  setInterval(() => load(true).catch(() => {}), 120000);
})();
