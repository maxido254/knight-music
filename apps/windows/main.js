const { app, BrowserWindow, shell, ipcMain } = require('electron');
const path = require('path');
const downloader = require('./downloader');

const URL_APP = 'https://maxido254.github.io/knight-music/';
const OFFLINE = 'data:text/html,' + encodeURIComponent(
  '<body style="background:#000;color:#fff;font-family:sans-serif;text-align:center;padding-top:20vh">' +
  '<h2>Connect to the internet once to set up</h2><a style="color:#fc3" href="' + URL_APP + '">Try again</a></body>');

function createWindow() {
  const win = new BrowserWindow({ width: 1200, height: 800, autoHideMenuBar: true,
    webPreferences: { preload: path.join(__dirname, 'preload.js') } });
  // Only the admin page may stay in this window, because it can use the downloader.
  win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith(URL_APP)) e.preventDefault(); });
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
  const fromSite = (fn) => (e, ...args) => {
    if (!e.senderFrame.url.startsWith(URL_APP)) throw new Error('Not allowed');
    return fn(...args);
  };
  ipcMain.handle('dl:list', fromSite(downloader.list));
  ipcMain.handle('dl:get', fromSite(downloader.get));
  app.whenReady().then(createWindow);
  app.on('window-all-closed', () => app.quit());
}
