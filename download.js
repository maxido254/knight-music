// The Download tab: asks your online download server (downloader/server.py) for songs,
// then hands each one to the normal upload queue.
const h = (tag, props, ...kids) => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...kids);
  return el;
};

const saved = (k) => { try { return localStorage.getItem(k) || ''; } catch { return ''; } };
const keep = (k, v) => { try { localStorage.setItem(k, v); } catch {} };
const server = h('input', { type: 'text', value: saved('kn_dl_server'), placeholder: 'https://knight-downloader.onrender.com' });
const password = h('input', { type: 'password', value: saved('kn_dl_password') });

async function call(path, body) {
  let url = server.value.trim().replace(/\/+$/, '');
  if (url && !/^https?:\/\//.test(url)) url = 'https://' + url;
  if (!url || !password.value) { settings.open = true; throw new Error('Fill in the server address and password first.'); }
  let r;
  try {
    r = await fetch(url + path, { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + encodeURIComponent(password.value) }, body: JSON.stringify(body) });
  } catch { throw new Error('Could not reach the download server. Check the address, wait a minute and try again.'); }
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
const playlist = h('input', { type: 'checkbox' });
const site = h('select', {}, h('option', { value: 'youtube' }, 'Search YouTube'), h('option', { value: 'soundcloud' }, 'Search SoundCloud'));
const settings = h('details', { className: 'card mt', open: !saved('kn_dl_server') },
  h('summary', {}, 'Server settings'),
  h('label', {}, 'Server address'), server,
  h('label', {}, 'Downloader password'), password);
const go = h('button', { className: 'btn primary' }, 'Download');
const status = h('div', { className: 'm mt', role: 'status' });
const list = h('div', { className: 'card mt', hidden: true });
const page = h('main', { hidden: true },
  h('h1', {}, 'Download music'),
  h('div', { className: 'card' },
    h('div', { className: 'row' }, input, go),
    h('div', { className: 'mt' }, site),
    h('label', { className: 'chk mt' }, playlist, ' Get the whole playlist (up to 50 songs)'),
    status),
  list,
  settings,
  h('div', { className: 'm mt' }, 'The server sleeps when unused, so the first song can take a minute or two. ',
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

async function run() {
  if (go.disabled || !input.value.trim()) return;
  go.disabled = true;
  list.replaceChildren(); list.hidden = true;
  status.textContent = 'Looking… (waking the server can take a minute)';
  try {
    const { songs } = await (await call('/list', { query: input.value, playlist: playlist.checked, site: site.value })).json();
    const rows = songs.map((s) => {
      const tag = h('span', { className: 'tag' }, 'Waiting');
      const note = h('div', { className: 'm' });
      list.append(h('div', { className: 'item' }, h('div', { className: 'grow' }, h('div', { className: 't' }, s.title), note), tag));
      return { ...s, tag, note };
    });
    list.hidden = false;
    const files = [];
    for (const [i, row] of rows.entries()) {
      status.textContent = `Downloading ${i + 1} of ${rows.length}…`;
      row.tag.textContent = 'Downloading…';
      try {
        const r = await call('/get', { url: row.url });
        const name = decodeURIComponent(r.headers.get('X-Filename') || 'song.mp3');
        files.push(new File([await r.blob()], name, { type: r.headers.get('Content-Type') || 'audio/mpeg' }));
        row.tag.textContent = 'Downloaded'; row.tag.className = 'tag ok';
      } catch (e) { row.tag.textContent = 'Failed'; row.tag.className = 'tag bad'; row.note.textContent = e.message; }
    }
    status.textContent = `${files.length} of ${rows.length} downloaded and sent to Upload.`;
    if (files.length) sendToUpload(files);
  } catch (e) { status.textContent = e.message; }
  go.disabled = false;
}
go.addEventListener('click', run);
input.addEventListener('keydown', (e) => { if (e.key === 'Enter') run(); });
