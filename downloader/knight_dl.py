#!/usr/bin/env python3
"""K-night download helper: runs yt-dlp on this computer for the Download tab of the admin page."""
import json, shutil, sys, tempfile
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote

import yt_dlp
from mutagen.easyid3 import EasyID3

PORT = 8765
ALLOWED = {'https://maxido254.github.io'}  # only your admin page may use the helper
MAX_PLAYLIST = 50


def target(query):
    """A link is used as it is; anything else is a YouTube search."""
    query = str(query or '').strip()
    if not query:
        raise ValueError('Type a song name or paste a link')
    return query if query.startswith(('https://', 'http://')) else f'ytsearch1:{query}'


def list_songs(query, playlist):
    opts = {'quiet': True, 'extract_flat': 'in_playlist', 'noplaylist': not playlist,
            'playlistend': MAX_PLAYLIST}
    with yt_dlp.YoutubeDL(opts) as y:
        info = y.extract_info(target(query), download=False)
    entries = info['entries'] if 'entries' in info else [info]
    out = [{'url': e.get('webpage_url') or e.get('url'), 'title': e.get('title') or e.get('url')}
           for e in entries if e]
    if not out:
        raise ValueError('Nothing found')
    return out


def tag(path, info):
    """Writes only real music details. Otherwise the page reads artist and title from the file name."""
    artists = info.get('artists') or ([info['artist']] if info.get('artist') else [])
    uploader = info.get('uploader') or ''
    if not artists and uploader.endswith(' - Topic'):
        artists = [uploader[:-len(' - Topic')]]
    if not artists:
        return
    try:
        t = EasyID3(path)
    except Exception:
        t = EasyID3()
    t['artist'] = artists
    t['title'] = info.get('track') or info.get('title') or path.stem
    if info.get('album'):
        t['album'] = info['album']
    t.save(path, v2_version=3)


def fetch(url, kbps, folder):
    opts = {
        'quiet': True, 'noplaylist': True, 'format': 'bestaudio/best', 'writethumbnail': True,
        'outtmpl': str(Path(folder) / '%(title).150B.%(ext)s'),
        'match_filter': yt_dlp.utils.match_filter_func('!is_live'),
        'postprocessors': [
            {'key': 'FFmpegThumbnailsConvertor', 'format': 'jpg', 'when': 'before_dl'},
            {'key': 'FFmpegExtractAudio', 'preferredcodec': 'mp3', 'preferredquality': str(kbps)},
            {'key': 'EmbedThumbnail'},
        ],
    }
    with yt_dlp.YoutubeDL(opts) as y:
        info = y.extract_info(target(url), download=True)
    if 'entries' in info:
        info = next(e for e in info['entries'] if e)
    files = list(Path(folder).glob('*.mp3'))
    if not files:
        raise ValueError('No sound was downloaded (live streams are skipped)')
    tag(files[0], info)
    return files[0]


class Handler(BaseHTTPRequestHandler):
    def allowed(self):
        # The Host check stops other sites reaching us through a renamed domain.
        return (self.headers.get('Origin') in ALLOWED
                and self.headers.get('Host') in (f'127.0.0.1:{PORT}', f'localhost:{PORT}'))

    def reply(self, code, body=b'', type_='application/json', extra=None):
        self.send_response(code)
        if self.headers.get('Origin') in ALLOWED:
            self.send_header('Access-Control-Allow-Origin', self.headers['Origin'])
            self.send_header('Access-Control-Expose-Headers', 'X-Filename')
            self.send_header('Vary', 'Origin')
        self.send_header('Content-Type', type_)
        self.send_header('Content-Length', str(len(body)))
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def json(self, code, data):
        self.reply(code, json.dumps(data).encode())

    def do_OPTIONS(self):
        if not self.allowed():
            return self.reply(403)
        self.reply(204, extra={'Access-Control-Allow-Methods': 'GET, POST',
                               'Access-Control-Allow-Headers': 'Content-Type',
                               'Access-Control-Allow-Private-Network': 'true'})

    def do_GET(self):
        if not self.allowed():
            return self.reply(403)
        self.json(200, {'ok': True}) if self.path == '/ping' else self.reply(404)

    def do_POST(self):
        if not self.allowed() or self.headers.get('Content-Type') != 'application/json':
            return self.reply(403)
        try:
            req = json.loads(self.rfile.read(min(int(self.headers.get('Content-Length', 0)), 10000)))
            if self.path == '/list':
                return self.json(200, {'songs': list_songs(req.get('query'), bool(req.get('playlist')))})
            if self.path == '/get':
                kbps = req.get('kbps') if req.get('kbps') in (96, 128, 192) else 128
                with tempfile.TemporaryDirectory() as folder:
                    f = fetch(req.get('url'), kbps, folder)
                    return self.reply(200, f.read_bytes(), 'audio/mpeg', {'X-Filename': quote(f.name)})
            self.reply(404)
        except Exception as e:
            self.json(500, {'error': str(e).replace('ERROR: ', '')[:300]})


if __name__ == '__main__':
    if not shutil.which('ffmpeg') or not shutil.which('ffprobe'):
        sys.exit('ffmpeg is missing. See downloader/README.md')
    print(f'K-night downloader is running on port {PORT}. Leave this window open.')
    ThreadingHTTPServer(('127.0.0.1', PORT), Handler).serve_forever()
