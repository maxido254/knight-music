// Same rules as the phone app, so the site shows the genre the app will use.
export const GENRES = ['Gospel', 'Afrobeats', 'Amapiano', 'Hip hop', 'R&B', 'Pop', 'Reggae', 'Dancehall', 'Bongo', 'Gengetone', 'Rock', 'Other'];
const gospelTag = /gospel|christian|worship|praise|hymn|spiritual|inspirational|church/;
const gospelWords = /\b(jesus|yesu|mungu|worship|praise|hallelujah|halleluyah|hosanna|jehovah|yahweh|christ|gospel)\b/;

export function songGenre(s) {
  if (s.category) return s.category;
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
