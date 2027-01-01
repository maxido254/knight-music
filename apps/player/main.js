const { app, BrowserWindow, ipcMain, globalShortcut, Menu } = require('electron');
const fs = require('fs');
const path = require('path');

let win;

function base(url) {
  let u = String(url || '').trim().replace(/\/+$/, '');
  if (!u) throw new Error('Type the music address first.');
  if (!/^https?:\/\//.test(u)) u = 'https://' + u;
  return u;
}

const cacheFile = () => path.join(app.getPath('userData'), 'library-cache.json');

// The song list. The last good copy is kept on the PC, so the app still opens without internet.
ipcMain.handle('library', async (_e, url) => {
  const root = base(url);
  try {
    let res = await fetch(root + '/library.json', { cache: 'no-store', signal: AbortSignal.timeout(20000) });
    if (res.status === 404) res = await fetch(root + '/songs.json', { cache: 'no-store', signal: AbortSignal.timeout(20000) });
    if (!res.ok) throw new Error('The music address answered ' + res.status);
    const text = await res.text();
    JSON.parse(text);
    fs.writeFile(cacheFile(), text, () => {});
    return { text, offline: false };
  } catch (e) {
    try { return { text: fs.readFileSync(cacheFile(), 'utf8'), offline: true }; }
    catch { throw new Error(e.message.includes('fetch failed') ? 'Could not reach the music address. Check it and your internet.' : e.message); }
  }
});

// A picture as data, so the page can read its colours for the glow behind the player.
ipcMain.handle('picture', async (_e, url) => {
  const res = await fetch(url, { signal: AbortSignal.timeout(15000) });
  if (!res.ok) throw new Error('No picture');
  const type = res.headers.get('content-type') || 'image/jpeg';
  return `data:${type};base64,` + Buffer.from(await res.arrayBuffer()).toString('base64');
});

function create() {
  Menu.setApplicationMenu(null);
  win = new BrowserWindow({
    width: 1280, height: 800, minWidth: 900, minHeight: 600,
    backgroundColor: '#0b0b10', title: 'K-night Music',
    titleBarStyle: 'hidden',
    titleBarOverlay: { color: '#0b0b10', symbolColor: '#d9c2ff', height: 38 },
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, autoplayPolicy: 'no-user-gesture-required' },
  });
  win.loadFile('index.html');
}

app.whenReady().then(() => {
  create();
  // The keyboard's play, next and previous keys work even when the window is behind others.
  for (const [key, name] of [['MediaPlayPause', 'play'], ['MediaNextTrack', 'next'], ['MediaPreviousTrack', 'prev']]) {
    globalShortcut.register(key, () => win && win.webContents.send('media', name));
  }
});
app.on('will-quit', () => globalShortcut.unregisterAll());
app.on('window-all-closed', () => app.quit());
