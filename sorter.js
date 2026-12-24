// Sorts songs that have no genre, one artist at a time, and saves as it goes. No buttons needed.
// Looks in Apple's music catalogue first, then in MusicBrainz. Only sets a genre it actually found.
import { jsonp } from './finder.js?v=28';
import { songGenre, mapGenre } from './genres.js?v=28';
import { splitNames } from './namer.js?v=28';

const TRIED = 'kn_nogenre';           // artists nobody knows: look again after two weeks
const AGAIN = 14 * 24 * 3600 * 1000;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const readTried = () => { try { return JSON.parse(localStorage.getItem(TRIED)) || {}; } catch { return {}; } };
const writeTried = (t) => { try { localStorage.setItem(TRIED, JSON.stringify(t)); } catch {} };
export const forgetTried = () => writeTried({});

const useful = (g) => (g && g !== 'Other' ? g : '');
const top = (list) => {
  const n = {};
  for (const g of list) if (g) n[g] = (n[g] || 0) + 1;
  return Object.entries(n).sort((a, b) => b[1] - a[1])[0]?.[0] || '';
};

async function fromApple(name, key) {
  const d = await jsonp(`https://itunes.apple.com/search?media=music&entity=song&limit=25&term=${encodeURIComponent(name)}`, 15000);
  const k = key(name);
  // the artist has to be one of the credited names, not just part of another name
  const mine = (d.results || []).filter((r) => key(r.artistName) === k || splitNames(r.artistName || '').some((n) => key(n) === k));
  return top(mine.map((r) => useful(mapGenre(r.primaryGenreName))));
}

async function fromMusicBrainz(name, key) {
  const q = `artist:"${name.replace(/["\\]/g, ' ')}"`;
  const r = await fetch(`https://musicbrainz.org/ws/2/artist/?fmt=json&limit=3&query=${encodeURIComponent(q)}`);
  if (!r.ok) throw new Error(`MusicBrainz ${r.status}`);
  const hit = ((await r.json()).artists || []).find((a) => key(a.name) === key(name));
  const tags = [...(hit?.tags || [])].sort((a, b) => b.count - a.count);
  for (const t of tags) { const g = useful(mapGenre(t.name)); if (g) return g; }
  return '';
}

let running = false;
/**
 * opts: songs() -> current list, artistsOf(song), key(name), save(mutate), show(text), busy() -> true to wait.
 */
export async function autoSort(opts) {
  if (running) return;
  running = true;
  const { songs, artistsOf, key, save, show, busy } = opts;
  try {
    const tried = readTried(), now = Date.now();
    const todo = new Map();
    for (const s of songs()) {
      if (songGenre(s)) continue;
      const a = artistsOf(s)[0], k = a ? key(a) : '';
      if (k && k !== 'unknown artist' && !(now - tried[k] < AGAIN)) todo.set(k, a);
    }
    if (!todo.size) return;

    const found = new Map();
    let i = 0, sorted = 0, appleFails = 0, netFails = 0;
    const flush = async () => {
      if (!found.size) return;
      const batch = new Map(found);
      await save((j) => {
        for (const s of j.songs) {
          if (s.category || songGenre(s)) continue;
          const g = batch.get(key(artistsOf(s)[0] || ''));
          if (g) s.category = g;
        }
        return j;
      });
      for (const k of batch.keys()) found.delete(k);
      sorted += batch.size;
    };

    for (const [k, name] of todo) {
      while (busy()) await sleep(5000);
      show(`Sorting genres: ${++i} of ${todo.size} artists · ${name}`);
      let genre = '', answered = false;
      if (appleFails < 5) {
        try { genre = await fromApple(name, key); answered = true; appleFails = 0; } catch { appleFails++; }
      }
      if (!genre) {
        try { genre = await fromMusicBrainz(name, key); answered = true; } catch {}
      }
      if (genre) { found.set(k, genre); netFails = 0; show(`Sorting genres: ${i} of ${todo.size} · ${name} → ${genre}`); }
      else if (answered) { tried[k] = now; writeTried(tried); netFails = 0; }
      else if (++netFails >= 8) { show('Genre sorting paused: the music catalogues are not answering. It will try again next time.'); break; }
      if (found.size >= 5) await flush();
      // Apple allows about 20 lookups a minute
      await sleep(appleFails ? 1500 : 3200);
      if (appleFails === 5) { show('Apple’s catalogue is not answering, trying again in a minute…'); await sleep(60000); appleFails = 4; }
    }
    await flush();
    if (netFails < 8) { show(`Genres sorted for ${sorted} artist${sorted === 1 ? '' : 's'}. The rest are not in the catalogues.`); await sleep(15000); show(''); }
  } catch (e) {
    show(`Genre sorting stopped: ${e.message}. It will try again next time.`);
  } finally {
    running = false;
  }
}
