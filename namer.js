// Turns messy file names / tag titles into a clean song title and artist list.
// "Nyashinski_-_Hello__Official_Music_Video_(720p)" -> Nyashinski / Hello
// "ckay_love_nwantiti_remix_ft._joeboy_amp_kuami_eugene_official_video_h264_77251" -> title "Love Nwantiti Remix", feat Joeboy + Kuami Eugene

const STRONG = 'official|video|audio|lyrics?|visuali[sz]er|hd|hq|uhd|4k|8k|\\d{3,4}p|h\\.?26[45]|x26[45]|mp3|mp4|m4a|wav|flac|vevo|hd video|full hd';
const WEAK = 'music|full|explicit|clean|new|version|song|out now|premiere|official';
const TOKEN = `(?:${STRONG}|${WEAK})`;
const RUN = new RegExp(`(?<![\\p{L}\\p{N}])${TOKEN}(?:[\\s.,|/\\-]+${TOKEN})*(?![\\p{L}\\p{N}])`, 'giu');
const STRONG_RE = new RegExp(`^(?:${STRONG})$`, 'i');
const FEAT_WORDS = '(?:feat\\.?|ft\\.?|featuring|ft)';

const sp = (s) => s.replace(/\s+/g, ' ').trim();

function stripNoiseRuns(s) {
  let removed = false;
  const out = s.replace(RUN, (m) => {
    const toks = m.split(/[\s.,|/\-]+/).filter(Boolean);
    if (toks.some((t) => STRONG_RE.test(t))) { removed = true; return ' '; }
    return m;
  });
  return { text: out, removed };
}

function titleCase(s) {
  const letters = s.replace(/[^\p{L}]/gu, '');
  if (!letters) return s;
  if (letters === letters.toLowerCase() || letters === letters.toUpperCase()) {
    return s.toLowerCase().replace(/(^|[\s(\[\-\/&])(\p{L})/gu, (_, a, b) => a + b.toUpperCase());
  }
  return s;
}

/** Removes "(Official Video)", "[720p]", "h264", ids and so on. */
export function cleanTitle(raw) {
  let s = String(raw ?? '').replace(/[\u0000-\u001f]/g, ' ');
  s = s.replace(/&amp;/gi, '&');
  // bracket groups: drop the ones that hold only noise, ids or codes
  s = s.replace(/[\(\[\{]([^\)\]\}]*)[\)\]\}]/g, (m, inner) => {
    const t = inner.trim();
    if (!t) return ' ';
    if (/^\d{1,3}$/.test(t)) return ' '; // copy counters such as (0), (1), [2]
    if (/^[A-Za-z0-9_-]{11}$/.test(t) && /\d/.test(t) && /[a-z]/i.test(t) && !/^\d+$/.test(t)) return ' '; // youtube id
    const { text } = stripNoiseRuns(' ' + t + ' ');
    const left = text.replace(/[\s.,|/\-\d]+/g, '');
    return left === '' && /[a-z]/i.test(t) ? ' ' : m;
  });
  const r = stripNoiseRuns(s);
  s = r.text;
  if (r.removed) s = s.replace(/[\s_\-]+\d{4,}\s*$/, ' '); // trailing id left behind
  s = s.replace(/\(\s*\)|\[\s*\]/g, ' ');
  s = s.replace(/\s+[-–—]\s*topic$/i, '').replace(/\s+-\s*$/, '').replace(/^\s*-\s+/, '');
  s = s.replace(/[\s|,\-–—_.]+$/g, '').replace(/^[\s|,_]+/, '');
  return sp(s);
}

export function splitNames(str) {
  return sp(str).split(/\s*(?:&|,|;|\+|\/|\s+and\s+|\s+x\s+|×|\s+with\s+)\s*/i).map(sp).filter(Boolean);
}

/** "Title ft. A & B" or "Title (feat. A)" -> { title, feat: [A, B] } */
export function splitFeat(str) {
  let s = sp(str), feat = [];
  const par = new RegExp(`\\s*[\\(\\[]\\s*${FEAT_WORDS}\\s+([^\\)\\]]+)[\\)\\]]`, 'i');
  let m = s.match(par);
  if (m) { feat = splitNames(m[1]); s = sp(s.replace(par, ' ')); }
  else {
    m = s.match(new RegExp(`\\s+${FEAT_WORDS}\\s+(.+)$`, 'i'));
    if (m) { feat = splitNames(m[1]); s = sp(s.slice(0, m.index)); }
  }
  return { title: s, feat };
}

function tidyArtist(a) {
  return sp(a.replace(/\s*-\s*topic$/i, '').replace(/vevo$/i, '').replace(/\s*\(official\)$/i, ''));
}

/**
 * Reads a file name (with or without extension).
 * -> { title, artists: [...], hasArtist }   artists is empty when the name does not say who sings.
 */
export function parseFilename(name) {
  let base = String(name ?? '').replace(/\.(mp3|m4a|aac|wav|flac|ogg|opus|wma|mp4|mkv|webm|mov|avi|3gp)$/i, '');
  base = base.replace(/_/g, ' ').replace(/(^|\s)amp(\s|$)/gi, '$1&$2');
  base = base.replace(/^\s*\d{1,3}\s*[-.)]\s+/, '');
  base = cleanTitle(base);
  let artistPart = '', titlePart = base;
  const m = base.match(/^(.+?)\s+[-–—]\s+(.+)$/);
  if (m) { artistPart = tidyArtist(m[1]); titlePart = m[2]; }
  const f = splitFeat(titlePart);
  const fa = artistPart ? splitFeat(artistPart) : { title: '', feat: [] };
  const artists = [];
  const add = (n) => { n = tidyArtist(n); if (n && !artists.some((x) => x.toLowerCase() === n.toLowerCase())) artists.push(n); };
  if (artistPart) splitNames(fa.title).forEach(add);
  fa.feat.forEach(add);
  f.feat.forEach(add);
  const fix = (t) => titleCase(t);
  return { title: fix(f.title || titlePart), artists: artists.map(fix), hasArtist: !!artistPart, feat: [...fa.feat, ...f.feat].map(fix) };
}

/**
 * No artist in the name: use catalogue matches ({artistName}) to find who starts the text.
 * text is a cleaned name without the feat part. Returns { artist, title } or null.
 */
export function splitWithCatalogue(text, results, key) {
  const t = key(text);
  let best = null;
  for (const r of results || []) {
    const first = splitNames(String(r.artistName || '').replace(new RegExp(`\\s+${FEAT_WORDS}\\s+.*$`, 'i'), ''))[0];
    if (!first) continue;
    const k = key(first);
    if (k.length >= 2 && t.startsWith(k + ' ') && (!best || k.length > key(best).length)) best = first;
  }
  if (!best) return null;
  const rest = sp(text.slice(best.length).replace(/^[\s\-–—:]+/, ''));
  return rest ? { artist: best, title: rest } : null;
}
