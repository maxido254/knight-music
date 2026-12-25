// The Download tab: asks the helper on this computer (downloader/knight_dl.py) for songs,
// then hands each MP3 to the normal upload queue.
const HELPER = 'http://127.0.0.1:8765';
const h = (tag, props, ...kids) => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...kids);
  return el;
};

async function call(path, body) {
  let r;
  try {
    r = await fetch(HELPER + path, body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {});
  } catch { throw new Error('The downloader is not running. Start it on this computer, then try again.'); }
  if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || `Downloader error ${r.status}`);
  return r;
}

const kbps = () => { try { return Number(localStorage.getItem('kn_kbps')) || 128; } catch { return 128; } };

const nav = document.querySelector('#nav');
const main = document.querySelector('#main');
const input = h('input', { type: 'search', className: 'grow', placeholder: 'Song name or link' });
const playlist = h('input', { type: 'checkbox' });
const go = h('button', { className: 'btn primary' }, 'Download');
const status = h('div', { className: 'm mt', role: 'status' });
const list = h('div', { className: 'card mt', hidden: true });
const page = h('main', { hidden: true },
  h('h1', {}, 'Download music'),
  h('div', { className: 'card' },
    h('div', { className: 'row' }, input, go),
    h('label', { className: 'chk mt' }, playlist, ' Get the whole playlist (up to 50 songs)'),
    status),
  list,
  h('div', { className: 'm mt' }, 'Needs the downloader running on this computer. ',
    h('a', { href: 'https://github.com/maxido254/knight-music/tree/main/downloader', target: '_blank', rel: 'noopener' }, 'How to set it up')));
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
  status.textContent = 'Looking…';
  try {
    const { songs } = await (await call('/list', { query: input.value, playlist: playlist.checked })).json();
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
        const r = await call('/get', { url: row.url, kbps: kbps() });
        const name = decodeURIComponent(r.headers.get('X-Filename') || 'song.mp3');
        files.push(new File([await r.blob()], name, { type: 'audio/mpeg' }));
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
