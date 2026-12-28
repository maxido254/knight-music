const { app, BrowserWindow, shell } = require('electron');

const URL_APP = 'https://maxido254.github.io/knight-music/';
const OFFLINE = 'data:text/html,' + encodeURIComponent(
  '<body style="background:#000;color:#fff;font-family:sans-serif;text-align:center;padding-top:20vh">' +
  '<h2>Connect to the internet once to set up</h2><a style="color:#fc3" href="' + URL_APP + '">Try again</a></body>');

function createWindow() {
  const win = new BrowserWindow({ width: 1200, height: 800, autoHideMenuBar: true });
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://')) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('did-fail-load', (e, code, desc, url, isMainFrame) => {
    if (isMainFrame && code !== -3) win.loadURL(OFFLINE);
  });
  win.loadURL(URL_APP);
}

if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.on('second-instance', () => { const [w] = BrowserWindow.getAllWindows(); if (w) { w.restore(); w.focus(); } });
  app.whenReady().then(createWindow);
  app.on('window-all-closed', () => app.quit());
}
