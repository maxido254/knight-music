// The same song saved twice is rarely the same file, so songs are matched on artist and name.
import { cleanTitle } from './namer.js?v=32';

const plain = (s) => String(s || '').normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
  .replace(/&/g, ' and ').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

/** "" when there is too little to compare. Remixes, live and sped-up versions keep their own name. */
export function songKey(s) {
  const artist = plain((s.artists || [])[0] || s.artist);
  if (!artist || artist === 'unknown artist') return '';
  let title = String(s.title || '').replace(/[\(\[]\s*(feat|ft|featuring)\b[^\)\]]*[\)\]]/gi, ' ').replace(/\s(feat\.?|ft\.?|featuring)\s.*$/i, '');
  title = plain(cleanTitle(title));
  if (title.startsWith(`${artist} `)) title = title.slice(artist.length + 1);
  return title ? `${artist}|${title}` : '';
}

/** Groups of songs that match. The first in each group is the one to keep: the earliest added. */
export function duplicateGroups(songs) {
  const groups = new Map();
  for (const s of songs) {
    const k = songKey(s);
    if (k) groups.set(k, [...(groups.get(k) || []), s]);
  }
  return [...groups.values()].filter((g) => g.length > 1).map((g) => [...g].sort((a, b) => (a.addedAt || 0) - (b.addedAt || 0)));
}
