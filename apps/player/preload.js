const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('knight', {
  // The bucket only answers the admin website, so the list and the pictures are fetched here, not in the page.
  library: (url) => ipcRenderer.invoke('library', url),
  picture: (url) => ipcRenderer.invoke('picture', url),
  onMedia: (fn) => ipcRenderer.on('media', (_e, key) => fn(key)),
});
