// yt-dlp on this computer: the same two jobs as downloader/server.py, with no server.
const { app } = require('electron');
const { execFile } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const bin = () => (app.isPackaged ? path.join(process.resourcesPath, 'bin') : path.join(__dirname, 'bin'));
const isLink = (s) => /^https?:\/\//.test(s);

function run(exe, args) {
  return new Promise((ok, fail) => {
    const env = { ...process.env, PYTHONUTF8: '1' };
    const key = Object.keys(env).find((k) => k.toUpperCase() === 'PATH') || 'PATH';
    env[key] = bin() + path.delimiter + (env[key] || ''); // ffmpeg and deno
    execFile(exe, args, { env, maxBuffer: 50 * 1024 * 1024, windowsHide: true, timeout: 10 * 60_000 }, (error, out, err) => {
      if (!error) return ok(out);
      const line = String(err).split('\n').find((l) => l.startsWith('ERROR: '));
      fail(new Error((line ? line.slice(7) : error.message).slice(0, 300)));
    });
  });
}

// yt-dlp runs from the user's own folder, so that it can update itself there.
let ready;
function ytdlp() {
  ready ||= (async () => {
    const exe = path.join(app.getPath('userData'), 'yt-dlp.exe');
    if (!fs.existsSync(exe)) fs.copyFileSync(path.join(bin(), 'yt-dlp.exe'), exe);
    await run(exe, ['-U']).catch(() => {});
    return exe;
  })().catch((e) => { ready = undefined; throw e; });
  return ready;
}

const BASE = ['--ignore-config', '--no-warnings', '--use-extractors', 'default,-generic'];

async function list(query, playlist, site) {
  const q = String(query || '').trim();
  if (!q) throw new Error('Type a song name or paste a link');
  const target = isLink(q) ? q : `${site === 'soundcloud' ? 'scsearch' : 'ytsearch'}100:${q}`;
  const info = JSON.parse(await run(await ytdlp(), [...BASE, '--flat-playlist', '-J',
    playlist ? '--yes-playlist' : '--no-playlist', '--playlist-end', '100', '--', target]));
  const songs = [];
  for (const e of info.entries || [info]) {
    const url = e && (e.webpage_url || e.url);
    if (!url || (e.duration || 0) >= 1500 || e.live_status === 'is_live') continue;
    const slug = url.split('?')[0].replace(/\/+$/, '').split('/').pop().replace(/-/g, ' ');
    songs.push({ url, title: e.title || slug, duration: Math.floor(e.duration || 0), by: e.channel || e.uploader || '' });
  }
  if (!songs.length) throw new Error('Nothing found');
  return { songs };
}

async function get(url) {
  if (!isLink(String(url))) throw new Error('Not a link');
  const exe = await ytdlp();
  const folder = fs.mkdtempSync(path.join(os.tmpdir(), 'knight-'));
  try {
    await run(exe, [...BASE, '--no-playlist', '--no-mtime', '--match-filter', '!is_live & duration<?1500',
      '-f', 'bestaudio[ext=m4a]/bestaudio[ext=mp3]/bestaudio/best',
      '-x', '--audio-format', 'm4a>m4a/mp3>mp3/mp3', '--audio-quality', '128K',
      '--embed-thumbnail', '--convert-thumbnails', 'jpg',
      '-o', path.join(folder, '%(artist&{} - |)s%(track,title).150B.%(ext)s'), '--', url]);
    const name = fs.readdirSync(folder).find((f) => /\.(m4a|mp3)$/.test(f));
    if (!name) throw new Error('No sound was downloaded (live streams and videos over 25 minutes are skipped)');
    return { name, type: name.endsWith('.m4a') ? 'audio/mp4' : 'audio/mpeg', data: fs.readFileSync(path.join(folder, name)) };
  } finally {
    fs.rmSync(folder, { recursive: true, force: true });
  }
}

module.exports = { list, get };
