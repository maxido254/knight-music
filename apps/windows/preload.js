const { contextBridge, ipcRenderer } = require('electron');

// Errors from the main process arrive with Electron's own prefix, which admins don't need.
const ask = (...args) => ipcRenderer.invoke(...args).catch((e) => {
  throw new Error(e.message.replace(/^Error invoking remote method '[^']+': (Error: )?/, ''));
});

contextBridge.exposeInMainWorld('knightDownloader', {
  list: (query, playlist, site) => ask('dl:list', query, playlist, site),
  get: (url) => ask('dl:get', url),
});
