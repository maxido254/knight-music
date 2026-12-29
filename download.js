// The Download tab: gets songs with the yt-dlp built into the admin app. In a plain browser it asks the
// K-night Downloader on a laptop (downloader/server.py) instead. Each song goes to the normal upload queue.
const h = (tag, props, ...kids) => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...kids);
  return el;
};

const saved = (k) => { try { return localStorage.getItem(k) || ''; } catch { return ''; } };
const keep = (k, v) => { try { localStorage.setItem(k, v); } catch {} };
const server = h('input', { type: 'text', value: saved('kn_dl_server'), placeholder: 'https://your-laptop.tail1234.ts.net' });
const password = h('input', { type: 'password', value: saved('kn_dl_password') });

// The Android app's bridge answers later, through window.knightDone.
function androidDownloader(native) {
  const waiting = new Map();
  let next = 0;
  window.knightDone = (id, error, result) => {
    const w = waiting.get(id);
    if (!w) return;
    waiting.delete(id);
    if (error) w.fail(new Error(error)); else w.ok(result);
  };
  const ask = (start) => new Promise((ok, fail) => { const id = ++next; waiting.set(id, { ok, fail }); start(id); });
  return {
    list: (query, playlist, site) => ask((id) => native.list(id, query, playlist, site)),
    async get(url) {
      const { name, type, size } = await ask((id) => native.get(id, url));
      const parts = [];
      for (let at = 0; at < size;) { // the song comes over in pieces, to spare the phone's memory
        const piece = Uint8Array.from(atob(native.read(at)), (c) => c.charCodeAt(0));
        if (!piece.length) throw new Error('Could not read the downloaded song');
        parts.push(piece);
        at += piece.length;
      }
      native.clear();
      return { name, type, data: new Blob(parts) };
    },
  };
}
const local = window.knightDownloader || (window.KnightNative ? androidDownloader(window.KnightNative) : null);

async function find(query, site) {
  if (local) return local.list(query, true, site);
  return (await call('/list', { query, playlist: true, site })).json();
}

async function fetchSong(url) {
  if (local) {
    const { name, type, data } = await local.get(url);
    return new File([data], name, { type });
  }
  const r = await call('/get', { url });
  const name = decodeURIComponent(r.headers.get('X-Filename') || 'song.mp3');
  return new File([await r.blob()], name, { type: r.headers.get('Content-Type') || 'audio/mpeg' });
}

async function call(path, body) {
  let url = server.value.trim().replace(/\/+$/, '');
  if (url && !/^https?:\/\//.test(url)) url = 'https://' + url;
  if (!url || !password.value) { settings.open = true; throw new Error('Fill in the server address and password first.'); }
  let r;
  try {
    r = await fetch(url + path, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + encodeURIComponent(password.value) }, body: JSON.stringify(body) });
  } catch { throw new Error('Could not reach the laptop. Check that K-night Downloader is started, and that the address is right.'); }
  if (!r.ok) {
    if (r.status === 401) settings.open = true;
    throw new Error((await r.json().catch(() => ({}))).error || `Download server error ${r.status}`);
  }
  keep('kn_dl_server', url); keep('kn_dl_password', password.value);
  return r;
}

const nav = document.querySelector('#nav');
const main = document.querySelector('#main');
const input = h('input', { type: 'search', className: 'grow', placeholder: 'Song name or link' });
const site = h('select', {}, h('option', { value: 'youtube' }, 'Search YouTube'), h('option', { value: 'soundcloud' }, 'Search SoundCloud'));
const settings = h('details', { className: 'card mt', open: !saved('kn_dl_server') },
  h('summary', {}, 'Server settings'),
  h('label', {}, 'Server address'), server,
  h('label', {}, 'Downloader password'), password);
const go = h('button', { className: 'btn primary' }, 'Search');
const all = h('input', { type: 'checkbox' });
const get = h('button', { className: 'btn primary', disabled: true }, 'Download selected');
const bar = h('div', { className: 'row mt', hidden: true }, h('label', { className: 'chk grow' }, all, ' Select all'), get);
const status = h('div', { className: 'm mt', role: 'status' });
const list = h('div', { className: 'card mt', hidden: true });
const page = h('main', { hidden: true },
  h('h1', {}, 'Download music'),
  h('div', { className: 'card' },
    h('div', { className: 'row' }, input, go),
    h('div', { className: 'mt' }, site),
    status,
    bar),
  list,
  local ? '' : settings,
  local ? '' : h('div', { className: 'm mt' }, 'The laptop running K-night Downloader must be on and online. ',
    h('a', { href: 'https://github.com/maxido254/knight-music/tree/main/downloader', target: '_blank', rel: 'noopener' }, 'Setup guide')));
const tab = h('button', {}, 'Download');
nav.children[0].after(tab);
main.after(page);

function show(on) {
  page.hidden = !on;
  main.hidden = on;
  tab.classList.toggle('on', on);
  if (on) for (const b of nav.children) if (b !== tab) b.classList.remove('on');
}
nav.addEventListener('click', (e) => {
  const b = e.target.closest('button');
  if (!b) return;
  show(b === tab);
  if (b !== tab) b.classList.add('on');
});

// Opens the Upload tab and drops the files there, exactly as if you had dragged them in.
function sendToUpload(files) {
  nav.querySelector('[data-v=upload]').click();
  const data = new DataTransfer();
  for (const f of files) data.items.add(f);
  main.querySelector('.drop').dispatchEvent(new DragEvent('drop', { dataTransfer: data, cancelable: true }));
}

let rows = [];
let busy = false;
const time = (sec) => (sec ? `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}` : '');

function count() {
  const n = rows.filter((r) => r.box.checked).length;
  get.disabled = busy || !n;
  get.textContent = n ? `Download selected (${n})` : 'Download selected';
  all.checked = n > 0 && n === rows.length;
}

/** Only shows what was found. Nothing is downloaded until songs are ticked. */
async function search() {
  if (busy || !input.value.trim()) return;
  busy = true; go.disabled = true;
  rows = []; list.replaceChildren(); list.hidden = true; bar.hidden = true;
  status.textContent = 'Searching… a long list can take a little while.';
  try {
    const { songs } = await find(input.value, site.value);
    rows = songs.map((s) => {
      const box = h('input', { type: 'checkbox' });
      const tag = h('span', { className: 'tag', hidden: true });
      const note = h('div', { className: 'm' }, [s.by, time(s.duration)].filter(Boolean).join(' · '));
      list.append(h('label', { className: 'item' }, box, h('div', { className: 'grow' }, h('div', { className: 't' }, s.title), note), tag));
      box.addEventListener('change', count);
      return { ...s, box, tag, note };
    });
    list.hidden = false; bar.hidden = false;
    status.textContent = `${rows.length} song${rows.length === 1 ? '' : 's'} found. Tick the ones you want.`;
  } catch (e) { status.textContent = e.message; }
  busy = false; go.disabled = false;
  count();
}

async function download() {
  const picked = rows.filter((r) => r.box.checked);
  if (busy || !picked.length) return;
  busy = true; go.disabled = true;
  for (const r of [...rows.map((x) => x.box), all, get]) r.disabled = true;
  const files = [];
  for (const [i, row] of picked.entries()) {
    status.textContent = `Downloading ${i + 1} of ${picked.length}…`;
    row.tag.hidden = false; row.tag.className = 'tag'; row.tag.textContent = 'Downloading…';
    try {
      files.push(await fetchSong(row.url));
      row.tag.textContent = 'Downloaded'; row.tag.className = 'tag ok'; row.box.checked = false;
    } catch (e) { row.tag.textContent = 'Failed'; row.tag.className = 'tag bad'; row.note.textContent = e.message; }
  }
  status.textContent = `${files.length} of ${picked.length} downloaded and sent to Upload.`;
  busy = false; go.disabled = false;
  for (const r of [...rows.map((x) => x.box), all]) r.disabled = false;
  count();
  if (files.length) sendToUpload(files);
}

all.addEventListener('change', () => { for (const r of rows) r.box.checked = all.checked; count(); });
go.addEventListener('click', search);
get.addEventListener('click', download);
input.addEventListener('keydown', (e) => { if (e.key === 'Enter') search(); });
