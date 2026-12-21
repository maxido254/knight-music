// Looks songs and artists up in Apple's public music catalogue (iTunes Search) to find genres and missing artist names.
import { jsonp } from './finder.js?v=26';
import { mapGenre } from './genres.js?v=26';
import { splitWithCatalogue } from './namer.js?v=26';

async function search(term, limit) {
  const d = await jsonp(`https://itunes.apple.com/search?media=music&entity=song&limit=${limit}&term=${encodeURIComponent(term)}`, 15000);
  return d.results || [];
}

/** Most common genre among this artist's songs in the catalogue, or null. */
export async function artistGenreOnline(name, key) {
  const k = key(name);
  const hits = (await search(name, 25)).filter((r) => key(r.artistName).includes(k));
  if (!hits.length) return null;
  const count = {};
  for (const r of hits) { const g = mapGenre(r.primaryGenreName); if (g) count[g] = (count[g] || 0) + 1; }
  const best = Object.entries(count).sort((a, b) => b[1] - a[1])[0];
  return best ? { genre: best[0], raw: hits.find((r) => mapGenre(r.primaryGenreName) === best[0]).primaryGenreName, n: hits.length } : null;
}

/** Artist name for a song whose file has none, matched on the exact title. */
export async function artistForTitle(title, key) {
  const k = key(title);
  const hit = (await search(title, 8)).find((r) => key(r.trackName) === k);
  return hit ? hit.artistName : null;
}

let lastCall = 0;
/** Name has no artist ("ckay love nwantiti remix"): ask the catalogue who starts it. Returns {artist,title} or null. */
export async function splitNameOnline(text, key) {
  const wait = lastCall + 3200 - Date.now();
  lastCall = Date.now() + Math.max(0, wait);
  if (wait > 0) await new Promise((r) => setTimeout(r, wait));
  try { return splitWithCatalogue(text, await search(text, 15), key); } catch { return null; }
}
