// Same rules as the phone app, so the site shows the genre the app will use.
export const GENRES = ['Gospel', 'Afrobeats', 'Amapiano', 'Hip hop', 'R&B', 'Pop', 'Reggae', 'Dancehall', 'Bongo', 'Gengetone', 'Drill', 'Kenyan Pop', 'Love songs', 'Rock', 'Other'];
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

// Kenyan styles come before the broad genres a music site would give.
const LOCAL = {};
for (const [genre, names] of Object.entries({
  Drill: ['Buruklyn Boyz', 'Wakadinali', 'Scar Mkadinali'],
  Gengetone: ['Sailors', 'Sailors Gang', 'Sailors 254', 'Boondocks Gang', 'Rico Gang', 'Zzero Sufuri', 'Mbogi Genje', 'Ssaru', 'Gwaash',
    'Spoiler 4t3', 'YBW Smith', 'Ethic', 'Ethic Entertainment', 'Ochungulo', 'Ochungulo Family', 'Father Moh', 'Ranz Cooby',
    'Mejja', 'Jua Cali', 'Nonini', 'Trio Mio', 'Exray', 'Exray Taniua'],
  'Kenyan Pop': ['Sauti Sol', 'Bensoul', 'Nyashinski', 'Otile Brown', 'Nadia Mukami', 'Bahati', 'Willy Paul', 'Arrow Bwoy', 'Masauti', 'Savara',
    'Bien', 'Chimano', 'Jovial', 'Nviiri', 'Nviiri the Storyteller', 'Tanasha Donna', 'Nikita Kering', 'Fena Gitu', 'Akothee',
    'Kapitani', 'Kapitan', 'Khaligraph Jones', 'Octopizzo', 'King Kaka', 'Nameless', 'Kristoff', 'Timmy Tdat', 'Femi One', 'Breeder LW',
    'Iyanii', 'Watendawili', 'Susumila', 'Kelechi Africana', 'Brown Mauzo', 'Stivo Simple Boy', 'Vivian', 'Elani', 'Lil Maina'],
})) for (const n of names) LOCAL[strip(n)] = genre;
const loveWords = /\b(love|loves|loved|lover|lovers|loving|mapenzi|penzi|upendo|nakupenda|moyo|valentine|sweetheart)\b/;

/** A Kenyan style or love song, from the artist or the title. "" when neither says so. */
export function localGenre(s) {
  const title = String(s.title || '').toLowerCase();
  if (s.category === 'Gospel' || gospelWords.test(title) || gospelTag.test(String(s.genre || '').toLowerCase())) return '';
  const names = [s.artist, ...(s.artists || [])];
  const styles = names.map((a) => LOCAL[strip(a)]);
  const mine = styles.find((g) => g === 'Drill' || g === 'Gengetone');
  // A Kenyan lead artist is filed only under a Kenyan style, love songs or gospel.
  const kenyan = s.kenyan || !!LOCAL[strip((s.artists || [])[0] || s.artist)];
  if (mine === 'Drill' || /\bdrill\b/.test(title)) return 'Drill';
  if (mine === 'Gengetone' || /\bgengetone\b/.test(title)) return 'Gengetone';
  if (s.category === 'Drill' || s.category === 'Gengetone') return s.category;
  if (loveWords.test(title)) return 'Love songs';
  return kenyan ? 'Kenyan Pop' : '';
}

export function songGenre(s) {
  if (s.catBy === 'admin' && s.category) return s.category;
  const local = localGenre(s);
  if (local) return local;
  if (s.category) return s.category;
  for (const a of [s.artist, ...(s.artists || [])]) if (KNOWN[strip(a)]) return KNOWN[strip(a)];
  const tag = String(s.genre || '').toLowerCase();
  if (gospelTag.test(tag) || gospelWords.test(`${s.title || ''} ${s.album || ''}`.toLowerCase())) return 'Gospel';
  if (!tag.trim()) return '';
  if (tag.includes('afro')) return 'Afrobeats';
  if (tag.includes('amapiano')) return 'Amapiano';
  if (tag.includes('drill')) return 'Drill';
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

/** Turns a genre name from an online catalogue into one of ours. */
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
  if (g.includes('drill')) return 'Drill';
  if (g.includes('hip') || g.includes('rap')) return 'Hip hop';
  if (/r&b|rnb|soul/.test(g)) return 'R&B';
  if (g.includes('rock') || g.includes('alternative')) return 'Rock';
  if (g.includes('pop')) return 'Pop';
  return 'Other';
}
