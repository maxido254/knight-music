"""K-night download server: runs yt-dlp online for the Download tab of the admin page."""
import hmac, json, os, shutil, sys, tempfile, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote

import mutagen
import yt_dlp

PORT = int(os.environ.get('PORT', 8765))
PASSWORD = os.environ.get('DOWNLOAD_PASSWORD', '')
ALLOWED = {os.environ.get('ADMIN_ORIGIN', 'https://maxido254.github.io')}
COOKIES = Path('/etc/secrets/cookies.txt')  # optional, for when YouTube asks the server to sign in
MAX_PLAYLIST = 50
BUSY = threading.Semaphore(1)  # a free server only has room for one download at a time
BASE = {'quiet': True, 'allowed_extractors': ['default', '-generic']}  # known sites only


def target(query, site='youtube'):
    """A link is used as it is; anything else is a search."""
    query = str(query or '').strip()
    if not query:
        raise ValueError('Type a song name or paste a link')
    return query if query.startswith(('https://', 'http://')) else f"{'scsearch1' if site == 'soundcloud' else 'ytsearch1'}:{query}"


def list_songs(query, playlist, site):
    opts = {**BASE, 'extract_flat': 'in_playlist', 'noplaylist': not playlist,
            'playlistend': MAX_PLAYLIST}
    with yt_dlp.YoutubeDL(opts) as y:
        info = y.extract_info(target(query, site), download=False)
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
    t = mutagen.File(path, easy=True)
    if t.tags is None:
        t.add_tags()
    t['artist'] = artists
    t['title'] = info.get('track') or info.get('title') or path.stem
    if info.get('album'):
        t['album'] = info['album']
    t.save()


def fetch(url, folder):
    opts = {
        **BASE, 'noplaylist': True, 'writethumbnail': True,
        'format': 'bestaudio[ext=m4a]/bestaudio[ext=mp3]/bestaudio/best',
        'outtmpl': str(Path(folder) / '%(title).150B.%(ext)s'),
        'match_filter': yt_dlp.utils.match_filter_func('!is_live & duration<?1500'),
        'postprocessors': [
            {'key': 'FFmpegThumbnailsConvertor', 'format': 'jpg', 'when': 'before_dl'},
            # m4a and mp3 are kept as they are (fast on a small server); the admin page shrinks big ones.
            {'key': 'FFmpegExtractAudio', 'preferredcodec': 'm4a>m4a/mp3>mp3/mp3', 'preferredquality': '128'},
            {'key': 'EmbedThumbnail'},
        ],
    }
    if COOKIES.exists():  # yt-dlp writes to the file, and Render's copy is read-only
        opts['cookiefile'] = shutil.copy(COOKIES, Path(folder) / 'cookies.txt')
    with yt_dlp.YoutubeDL(opts) as y:
        info = y.extract_info(target(url), download=True)
    if 'entries' in info:
        info = next(e for e in info['entries'] if e)
    files = [f for f in Path(folder).iterdir() if f.suffix in ('.m4a', '.mp3')]
    if not files:
        raise ValueError('No sound was downloaded (live streams and videos over 25 minutes are skipped)')
    tag(files[0], info)
    return files[0]


class Handler(BaseHTTPRequestHandler):
    def from_admin_page(self):
        return self.headers.get('Origin') in ALLOWED

    def signed_in(self):
        given = self.headers.get('Authorization', '').encode()
        return hmac.compare_digest(given, f'Bearer {quote(PASSWORD)}'.encode())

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
        if not self.from_admin_page():
            return self.reply(403)
        self.reply(204, extra={'Access-Control-Allow-Methods': 'GET, POST',
                               'Access-Control-Allow-Headers': 'Authorization, Content-Type'})

    def do_GET(self):  # Render calls this to see that the server is up
        self.json(200, {'ok': True}) if self.path == '/ping' else self.reply(404)

    def do_POST(self):
        if not self.from_admin_page():
            return self.reply(403)
        if not self.signed_in():
            return self.json(401, {'error': 'Wrong downloader password'})
        try:
            req = json.loads(self.rfile.read(min(int(self.headers.get('Content-Length', 0)), 10000)))
            if self.path == '/list':
                songs = list_songs(req.get('query'), bool(req.get('playlist')), req.get('site'))
                return self.json(200, {'songs': songs})
            if self.path == '/get':
                with BUSY, tempfile.TemporaryDirectory() as folder:
                    f = fetch(req.get('url'), folder)
                    type_ = 'audio/mp4' if f.suffix == '.m4a' else 'audio/mpeg'
                    return self.reply(200, f.read_bytes(), type_, {'X-Filename': quote(f.name)})
            self.reply(404)
        except Exception as e:
            msg = str(e).replace('ERROR: ', '')
            if 'not a bot' in msg:
                msg = 'YouTube blocked the server. Choose SoundCloud, or see "YouTube blocked" in the setup guide.'
            self.json(500, {'error': msg[:300]})


if __name__ == '__main__':
    if len(PASSWORD) < 8:
        sys.exit('Set DOWNLOAD_PASSWORD (8 characters or more) in the server settings')
    print(f'K-night download server on port {PORT}', flush=True)
    ThreadingHTTPServer(('0.0.0.0', PORT), Handler).serve_forever()
