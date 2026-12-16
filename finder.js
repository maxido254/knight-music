// Looks up artist pictures online: Deezer first (exact name match), Wikipedia as a backup.
export const jsonp = (url, timeout = 10000) => new Promise((ok, no) => {
  const cb = 'kn_jp_' + Math.random().toString(36).slice(2);
  const s = document.createElement('script');
  const done = (fn, v) => { clearTimeout(t); delete window[cb]; s.remove(); fn(v); };
  const t = setTimeout(() => done(no, new Error('timeout')), timeout);
  window[cb] = (d) => done(ok, d);
  s.onerror = () => done(no, new Error('blocked'));
  s.src = `${url}${url.includes('?') ? '&' : '?'}output=jsonp&callback=${cb}`;
  document.head.append(s);
});

async function fromDeezer(name, key) {
  const d = await jsonp(`https://api.deezer.com/search/artist?q=${encodeURIComponent(name)}&limit=10`);
  const hit = (d.data || []).find((a) => key(a.name) === key(name) && a.picture_xl && !a.picture_xl.includes('/artist//'));
  return hit ? { url: hit.picture_xl, source: 'Deezer', label: hit.name, sure: true } : null;
}

async function fromWikipedia(name, key) {
  const u = `https://en.wikipedia.org/w/api.php?action=query&format=json&origin=*&generator=search&gsrsearch=${encodeURIComponent(name + ' musician')}&gsrlimit=4&prop=pageimages&piprop=thumbnail&pithumbsize=600&pilimit=4`;
  const j = await (await fetch(u)).json();
  const pages = Object.values(j.query?.pages || {}).sort((a, b) => a.index - b.index).filter((p) => p.thumbnail?.source);
  const p = pages[0];
  if (!p) return null;
  const k = key(name), t = key(p.title);
  return { url: p.thumbnail.source, source: 'Wikipedia', label: p.title, sure: t === k || t.startsWith(k + ' (') };
}

/** Best guess for one artist, or null. Never throws. */
export async function findArtistPicture(name, key) {
  for (const f of [fromDeezer, fromWikipedia]) {
    try { const r = await f(name, key); if (r) return r; } catch {}
  }
  return null;
}

/** Downloads a picture. Falls back to a free image proxy when the source blocks the browser. */
export async function fetchImage(url) {
  const tries = [url, `https://images.weserv.nl/?url=${encodeURIComponent(url.replace(/^https?:\/\//, ''))}&w=600&h=600&fit=cover&output=jpg`];
  for (const u of tries) {
    try {
      const r = await fetch(u);
      if (r.ok) { const b = await r.blob(); if (b.size > 500) return b; }
    } catch {}
  }
  throw new Error('Could not download the picture');
}
