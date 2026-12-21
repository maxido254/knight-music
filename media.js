import { Mp3Encoder } from './vendor/mp3-encoder.js';

export const VIDEO_EXTS = ['mp4', 'm4v', 'mov', 'webm', 'mkv'];
const tick = () => new Promise((r) => setTimeout(r, 0));

/** Decodes the sound of an audio or video file. Throws if this browser can't read it. */
async function decode(file) {
  // An offline context has no limit on how many can exist (live AudioContexts are capped and made big batches stall).
  const buf = await file.arrayBuffer();
  const Off = window.OfflineAudioContext || window.webkitOfflineAudioContext;
  return await new Off(2, 44100, 44100).decodeAudioData(buf);
}

/** Turns any audio/video file into an MP3 at the chosen bitrate. Returns { blob, durationSec }. */
export async function toMp3(file, kbps, onProgress = () => {}) {
  let audio;
  try { audio = await decode(file); }
  catch { throw new Error('This browser could not read the sound in this file. Try Chrome, or convert it to MP3 first.'); }
  const channels = Math.min(2, audio.numberOfChannels);
  const enc = new Mp3Encoder(channels, audio.sampleRate, kbps);
  const toI16 = (f) => { const o = new Int16Array(f.length); for (let i = 0; i < f.length; i++) { const v = Math.max(-1, Math.min(1, f[i])); o[i] = v < 0 ? v * 0x8000 : v * 0x7fff; } return o; };
  // Long recordings use a lot of memory when decoded: refuse the monster ones instead of freezing the whole page.
  if (audio.length > 44100 * 60 * 40) throw new Error('This file is longer than 40 minutes, too big to convert in the browser. Upload it as MP3 instead.');
  const L = audio.getChannelData(0), R = channels === 2 ? audio.getChannelData(1) : null;
  const parts = [];
  const step = 1152 * 40;
  const left = { length: L.length };
  for (let i = 0; i < left.length; i += step) {
    // converted a piece at a time, so there is no second full-size copy of the song in memory
    const l = toI16(L.subarray(i, i + step));
    const chunk = R ? enc.encodeBuffer(l, toI16(R.subarray(i, i + step))) : enc.encodeBuffer(l);
    if (chunk.length) parts.push(chunk);
    onProgress(Math.min(1, i / left.length));
    if ((i / step) % 8 === 0) await tick(); // keep the page responsive
  }
  const end = enc.flush();
  if (end.length) parts.push(end);
  return { blob: new Blob(parts, { type: 'audio/mpeg' }), durationSec: Math.round(audio.duration * 10) / 10 };
}

function canvasToJpeg(canvas, q = 0.86) {
  return new Promise((res) => canvas.toBlob(async (b) => res(new Uint8Array(await b.arrayBuffer())), 'image/jpeg', q));
}

/** Square-crops an image (blob) to at most `max` pixels and saves it as a small JPEG. */
export async function shrinkImage(blob, max = 600) {
  const bmp = await createImageBitmap(blob);
  const side = Math.min(bmp.width, bmp.height);
  const size = Math.min(max, side);
  const c = document.createElement('canvas');
  c.width = c.height = size;
  c.getContext('2d').drawImage(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side, 0, 0, size, size);
  bmp.close?.();
  return canvasToJpeg(c);
}

/** A picture from a video, taken a fifth of the way in so it skips black intro frames. */
export async function videoFrame(file) {
  const url = URL.createObjectURL(file);
  try {
    const v = document.createElement('video');
    v.muted = true; v.preload = 'auto'; v.src = url;
    await new Promise((ok, no) => { v.onloadeddata = ok; v.onerror = () => no(new Error('no video')); setTimeout(() => no(new Error('timeout')), 15000); });
    v.currentTime = Math.min(Math.max(1, (v.duration || 10) * 0.2), (v.duration || 2) - 0.1);
    await new Promise((ok) => { v.onseeked = ok; setTimeout(ok, 5000); });
    if (!v.videoWidth) return null;
    const side = Math.min(v.videoWidth, v.videoHeight), size = Math.min(600, side);
    const c = document.createElement('canvas');
    c.width = c.height = size;
    c.getContext('2d').drawImage(v, (v.videoWidth - side) / 2, (v.videoHeight - side) / 2, side, side, 0, 0, size, size);
    return await canvasToJpeg(c);
  } catch { return null; }
  finally { URL.revokeObjectURL(url); }
}

/** A designed cover for songs that have none: colour from the artist name, big initial, title underneath. */
export async function generatedCover(title, artist) {
  const seed = [...(artist + title)].reduce((a, ch) => (a * 31 + ch.charCodeAt(0)) >>> 0, 7);
  const hue = seed % 360;
  const c = document.createElement('canvas');
  c.width = c.height = 600;
  const g = c.getContext('2d');
  const grad = g.createLinearGradient(0, 0, 600, 600);
  grad.addColorStop(0, `hsl(${hue} 80% 52%)`);
  grad.addColorStop(1, `hsl(${(hue + 55) % 360} 70% 14%)`);
  g.fillStyle = grad; g.fillRect(0, 0, 600, 600);
  g.fillStyle = 'rgba(255,255,255,.08)';
  for (const r of [120, 200, 280]) { g.beginPath(); g.arc(470, 130, r, 0, Math.PI * 2); g.fill(); }
  g.fillStyle = 'rgba(255,255,255,.92)';
  g.font = '700 260px Georgia, serif'; g.textAlign = 'left'; g.textBaseline = 'alphabetic';
  g.fillText((title.trim()[0] || '♪').toUpperCase(), 50, 360);
  g.font = '600 38px system-ui, sans-serif';
  const fit = (t, w) => { while (g.measureText(t).width > w && t.length > 3) t = t.slice(0, -2) + '…'; return t; };
  g.fillText(fit(title, 500), 50, 470);
  g.fillStyle = 'rgba(255,255,255,.7)'; g.font = '500 30px system-ui, sans-serif';
  g.fillText(fit(artist, 500), 50, 515);
  return canvasToJpeg(c);
}
