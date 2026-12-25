// Finds who a song is by, when the file name does not say, using Deezer's public catalogue.
import { jsonp } from './finder.js?v=31';
import { splitWithCatalogue } from './namer.js?v=31';

async function search(term) {
  const d = await jsonp(`https://api.deezer.com/search?limit=15&q=${encodeURIComponent(term)}`, 15000);
  return (d.data || []).map((r) => ({ artistName: r.artist?.name || '', trackName: r.title || '' }));
}

let lastCall = 0;
/** Name has no artist ("ckay love nwantiti remix"): ask the catalogue who starts it. Returns {artist,title} or null. */
export async function splitNameOnline(text, key) {
  const wait = lastCall + 300 - Date.now();
  lastCall = Date.now() + Math.max(0, wait);
  if (wait > 0) await new Promise((r) => setTimeout(r, wait));
  try { return splitWithCatalogue(text, await search(text), key); } catch { return null; }
}
