// Same rules as the phone app, so the site shows the genre the app will use.
export const GENRES = ['Gospel', 'Afrobeats', 'Amapiano', 'Hip hop', 'R&B', 'Pop', 'Reggae', 'Dancehall', 'Bongo', 'Gengetone', 'Rock', 'Other'];
const gospelTag = /gospel|christian|worship|praise|hymn|spiritual|inspirational|church/;
const gospelWords = /\b(jesus|yesu|mungu|worship|praise|hallelujah|halleluyah|hosanna|jehovah|yahweh|christ|gospel)\b/;

const strip = (n) => String(n || '').normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/\s+/g, '');
const KNOWN = {};
for (const [genre, names] of Object.entries({
  Dancehall: ['Vybz Kartel', 'Masicka', 'Masick', 'Busy Signal', 'Christopher Martin', 'Eschoninco', 'Demarco', 'Konshens', 'Shenseea', 'Alaine', 'Jada Kingdom', 'Rickman'],
  'Hip hop': ['Drake', 'Chris Brown', 'Migos', 'Mifos', 'Offset', 'Takeoff', 'Quavo', 'Future'],
  Gengetone: ['Spoiler 4t3', 'YBW Smith', 'Ethic', 'Ethic Entertainment', 'Ochungulo', 'Ochungulo Family', 'Father Moh', 'Ranz Cooby'],
  Reggae: ['Chronixx'],
})) for (const n of names) KNOWN[strip(n)] = genre;

export function songGenre(s) {
  if (s.category) return s.category;
  for (const a of [s.artist, ...(s.artists || [])]) if (KNOWN[strip(a)]) return KNOWN[strip(a)];
  const tag = String(s.genre || '').toLowerCase();
  if (gospelTag.test(tag) || gospelWords.test(`${s.title || ''} ${s.album || ''}`.toLowerCase())) return 'Gospel';
  if (!tag.trim()) return '';
  if (tag.includes('afro')) return 'Afrobeats';
  if (tag.includes('amapiano')) return 'Amapiano';
  if (tag.includes('hip') || tag.includes('rap')) return 'Hip hop';
  if (/r&b|rnb|soul/.test(tag)) return 'R&B';
  if (tag.includes('dancehall')) return 'Dancehall';
  if (tag.includes('reggae')) return 'Reggae';
  if (tag.includes('bongo')) return 'Bongo';
  if (tag.includes('genge')) return 'Gengetone';
  if (tag.includes('rock')) return 'Rock';
  if (tag.includes('pop')) return 'Pop';
  return 'Other';
}

export const isKnownArtist = (name) => !!KNOWN[strip(name)];

/** Turns a genre name from an online catalogue (iTunes) into one of ours. */
export function mapGenre(raw) {
  const g = String(raw || '').toLowerCase();
  if (!g) return '';
  if (/gospel|christian|worship|praise/.test(g)) return 'Gospel';
  if (g.includes('dancehall')) return 'Dancehall';
  if (g.includes('reggae')) return 'Reggae';
  if (g.includes('amapiano')) return 'Amapiano';
  if (g.includes('genge')) return 'Gengetone';
  if (g.includes('bongo')) return 'Bongo';
  if (g.includes('afro') || g.includes('african')) return 'Afrobeats';
  if (g.includes('hip') || g.includes('rap')) return 'Hip hop';
  if (/r&b|rnb|soul/.test(g)) return 'R&B';
  if (g.includes('rock') || g.includes('alternative')) return 'Rock';
  if (g.includes('pop')) return 'Pop';
  return 'Other';
}
