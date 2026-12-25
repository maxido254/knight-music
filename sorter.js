// Sorts songs that have no genre, one artist at a time, and saves as it goes. No buttons needed.
// Asks Wikipedia, Wikidata, MusicBrainz, TheAudioDB and Deezer. Only sets a genre it actually found.
import { jsonp } from './finder.js?v=32';
import { songGenre, mapGenre, localGenre } from './genres.js?v=32';
import { splitNames } from './namer.js?v=32';

const TRIED = 'kn_nogenre4';           // artists nobody knows: look again after two weeks
const AGAIN = 14 * 24 * 3600 * 1000;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const readTried = () => { try { return JSON.parse(localStorage.getItem(TRIED)) || {}; } catch { return {}; } };
const writeTried = (t) => { try { localStorage.setItem(TRIED, JSON.stringify(t)); } catch {} };
const readChecked = () => { try { return JSON.parse(localStorage.getItem('kn_checked2')) || {}; } catch { return {}; } };
const writeChecked = (t) => { try { localStorage.setItem('kn_checked2', JSON.stringify(t)); } catch {} };
export const forgetTried = () => { writeTried({}); writeChecked({}); };

const useful = (g) => (g && g !== 'Other' ? g : '');
const top = (list) => {
  const n = {};
  for (const g of list) if (g) n[g] = (n[g] || 0) + 1;
  return Object.entries(n).sort((a, b) => b[1] - a[1])[0]?.[0] || '';
};

const enc = encodeURIComponent;
const getJson = async (url) => {
  const stop = new AbortController();
  const t = setTimeout(() => stop.abort(), 12000);
  try {
    const r = await fetch(url, { signal: stop.signal });
    if (!r.ok) throw new Error(`${r.status}`);
    return await r.json();
  } finally { clearTimeout(t); }
};
const MUSIC = /singer|rapper|musician|band\b|music|vocalist|songwriter|record producer|\bdj\b|deejay|recording artist|choir/i;

const kenyans = new Set();              // artists a source says are Kenyan

// Genre words in the order an article would use them. The first one mentioned wins.
const WORDS = [
  [/gengetone|\bgenge\b/i, 'Gengetone'], [/bongo flava|bongo fleva/i, 'Bongo'], [/gospel|christian music|worship/i, 'Gospel'],
  [/amapiano/i, 'Amapiano'], [/\bdrill\b/i, 'Drill'], [/dancehall/i, 'Dancehall'], [/reggae/i, 'Reggae'], [/afrobeats?|afro-?pop|afro-?fusion/i, 'Afrobeats'],
  [/hip[ -]?hop|rapper|\brap\b|drill music/i, 'Hip hop'], [/r&b|rhythm and blues|\bsoul\b/i, 'R&B'], [/\brock band|rock music|\brock\b/i, 'Rock'],
  [/\bpop\b/i, 'Pop'],
];

async function fromWikipedia(name, key) {
  const d = await getJson(`https://en.wikipedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrsearch=${enc(name + ' musician')}&gsrlimit=5&prop=extracts&exintro=1&explaintext=1&exlimit=5`);
  const k = key(name);
  const page = Object.values(d.query?.pages || {}).sort((a, b) => a.index - b.index).find((p) => {
    const t = key(p.title);
    return (t === k || t.startsWith(`${k} (`) || t.startsWith(`${k}(`)) && MUSIC.test(p.extract || '');
  });
  if (!page) return '';
  if (/kenyan/i.test(page.extract.slice(0, 300))) kenyans.add(k);
  const text = page.extract.slice(0, 600);
  const hits = WORDS.map(([re, g]) => [text.search(re), g]).filter(([at]) => at >= 0).sort((a, b) => a[0] - b[0]);
  return hits[0]?.[1] || '';
}

async function fromWikidata(name, key) {
  const base = 'https://www.wikidata.org/w/api.php?format=json&origin=*';
  const found = await getJson(`${base}&action=wbsearchentities&language=en&type=item&limit=5&search=${enc(name)}`);
  const hit = (found.search || []).find((e) => key(e.label || '') === key(name) && MUSIC.test(e.description || ''));
  if (!hit) return '';
  const d = await getJson(`${base}&action=wbgetentities&props=claims&ids=${hit.id}`);
  const ids = (d.entities?.[hit.id]?.claims?.P136 || []).map((c) => c.mainsnak?.datavalue?.value?.id).filter(Boolean).slice(0, 6);
  if (!ids.length) return '';
  const l = await getJson(`${base}&action=wbgetentities&props=labels&languages=en&ids=${ids.join('|')}`);
  return top(ids.map((id) => useful(mapGenre(l.entities?.[id]?.labels?.en?.value))));
}

async function fromMusicBrainz(name, key) {
  const q = `artist:"${name.replace(/["\\]/g, ' ')}"`;
  const d = await getJson(`https://musicbrainz.org/ws/2/artist/?fmt=json&limit=3&query=${enc(q)}`);
  const hit = (d.artists || []).find((a) => key(a.name) === key(name));
  if (hit?.country === 'KE') kenyans.add(key(name));
  const tags = [...(hit?.tags || [])].sort((a, b) => b.count - a.count);
  return top(tags.map((t) => useful(mapGenre(t.name))));
}

async function fromAudioDb(name, key) {
  const d = await getJson(`https://www.theaudiodb.com/api/v1/json/123/search.php?s=${enc(name)}`);
  const a = (d.artists || []).find((x) => key(x.strArtist || '') === key(name));
  return a ? useful(mapGenre(a.strGenre)) || useful(mapGenre(a.strStyle)) : '';
}

const DEEZER = { 116: 'Hip hop', 132: 'Pop', 144: 'Reggae', 152: 'Rock', 165: 'R&B', 169: 'R&B', 186: 'Gospel', 2: 'Afrobeats' };
const deezer = async (path) => {
  const d = await jsonp(`https://api.deezer.com/${path}`, 12000);
  if (d.error) throw new Error('Deezer is busy');
  return d.data || [];
};
async function fromDeezer(name, key) {
  const hit = (await deezer(`search/artist?limit=10&q=${enc(name)}`)).find((a) => key(a.name) === key(name));
  if (!hit) return '';
  return top((await deezer(`artist/${hit.id}/albums?limit=50`)).map((al) => DEEZER[al.genre_id]));
}

// Written descriptions are the most telling; "African Music" or "Pop" from a shop catalogue says the least.
const SOURCES = [[fromWikipedia, 3], [fromWikidata, 2.5], [fromMusicBrainz, 2.5], [fromAudioDb, 2], [fromDeezer, 1.5]];

/** Asks every source at once and takes the genre with the most support. */
async function lookUp(name, key) {
  const results = await Promise.allSettled(SOURCES.map(([ask]) => ask(name, key)));
  const votes = {};
  results.forEach((r, i) => {
    const g = r.status === 'fulfilled' ? r.value : '';
    if (g) votes[g] = (votes[g] || 0) + SOURCES[i][1] * (g === 'Pop' || g === 'Afrobeats' ? 0.6 : 1);
  });
  let genre = Object.entries(votes).sort((a, b) => b[1] - a[1])[0]?.[0] || '';
  if (kenyans.has(key(name)) && !['Gospel', 'Drill', 'Gengetone'].includes(genre)) genre = 'Kenyan Pop';
  return {
    genre,
    answered: results.filter((r) => r.status === 'fulfilled').length,
  };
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
    // Kenyan styles and love songs need no lookup: fix those first, including ones filed under a broad genre.
    const relabel = (s) => s.catBy !== 'admin' && localGenre(s) && s.category !== localGenre(s);
    const wrong = songs().filter(relabel).length;
    if (wrong) {
      show(`Moving ${wrong} song${wrong === 1 ? '' : 's'} to Kenyan genres and love songs…`);
      await save((j) => { for (const s of j.songs) if (relabel(s)) s.category = localGenre(s); return j; });
    }

    const tried = readTried(), now = Date.now();
    const checked = readChecked();
    // Songs already under a broad genre get one more look, in case the artist is Kenyan or does drill or gengetone.
    const broad = (s) => s.catBy !== 'admin' && ['Hip hop', 'Afrobeats', 'Pop', 'R&B', 'Dancehall', 'Reggae', 'Bongo', 'Rock', 'Other'].includes(s.category);
    const todo = new Map();
    for (const s of songs()) {
      const blank = !songGenre(s);
      if (!blank && !broad(s)) continue;
      const a = artistsOf(s)[0], k = a ? key(a) : '';
      if (k && k !== 'unknown artist' && !(now - tried[k] < AGAIN) && (blank || !checked[k])) todo.set(k, a);
    }
    if (!todo.size) { if (wrong) { show('Genres sorted.'); await sleep(8000); show(''); } return; }

    const found = new Map();
    let i = 0, sorted = 0, netFails = 0;
    const flush = async () => {
      if (!found.size) return;
      const batch = new Map(found);
      await save((j) => {
        for (const s of j.songs) {
          const g = batch.get(key(artistsOf(s)[0] || ''));
          if (!g || s.catBy === 'admin') continue;
          if (kenyans.has(key(artistsOf(s)[0] || ''))) {
            s.kenyan = true;
            if (s.category !== 'Gospel' && g !== 'Gospel') { s.category = localGenre({ ...s, category: g }) || g; continue; }
          }
          if (!songGenre(s) || (broad(s) && ['Kenyan Pop', 'Drill', 'Gengetone'].includes(g))) s.category = g;
        }
        return j;
      });
      for (const k of batch.keys()) found.delete(k);
      sorted += batch.size;
    };

    for (const [k, name] of todo) {
      while (busy()) await sleep(5000);
      show(`Sorting genres: ${++i} of ${todo.size} artists · ${name}`);
      const { genre, answered } = await lookUp(name, key);
      if (answered >= 3) { checked[k] = 1; writeChecked(checked); }
      if (genre) { found.set(k, genre); netFails = 0; show(`Sorting genres: ${i} of ${todo.size} · ${name} → ${genre}`); }
      else if (answered >= 3) { tried[k] = now; writeTried(tried); netFails = 0; }
      else if (!answered && ++netFails >= 8) { show('Genre sorting paused: the music sites are not answering. It will try again next time.'); break; }
      if (found.size >= 5) await flush();
      await sleep(1200); // MusicBrainz asks for no more than one request a second
    }
    await flush();
    if (netFails < 8) { show(`Genres sorted for ${sorted} artist${sorted === 1 ? '' : 's'}. The rest are not listed anywhere it looked.`); await sleep(15000); show(''); }
  } catch (e) {
    show(`Genre sorting stopped: ${e.message}. It will try again next time.`);
  } finally {
    running = false;
  }
}
