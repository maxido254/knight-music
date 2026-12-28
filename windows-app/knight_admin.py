"""K-night Admin for Windows: a native window, no browser. Songs are saved for offline play."""
import ctypes, hashlib, json, mimetypes, os, time, tkinter as tk
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from tkinter import filedialog, messagebox, simpledialog, ttk
import boto3, keyring, mutagen
from botocore.config import Config
from botocore.exceptions import ClientError, ConnectionError as NoNet

HOME = Path(os.environ.get('APPDATA') or Path.home()) / 'KnightAdmin'
SONGS = HOME / 'songs'
SONGS.mkdir(parents=True, exist_ok=True)
LIST = HOME / 'library.json'
cfg = json.loads(keyring.get_password('KnightAdmin', 'cfg') or 'null')  # Windows Credential Manager
pool = ThreadPoolExecutor(1)  # one job at a time


def s3():
    return boto3.client('s3', endpoint_url=f'https://{cfg[1]}.r2.cloudflarestorage.com', region_name='auto',
                        aws_access_key_id=cfg[3], aws_secret_access_key=cfg[4],
                        config=Config(request_checksum_calculation='when_required',
                                      response_checksum_validation='when_required'))


def get_json(key):
    try:
        r = s3().get_object(Bucket=cfg[2], Key=key)
        return json.loads(r['Body'].read()), r['ETag']
    except ClientError as e:
        if e.response['Error']['Code'] in ('NoSuchKey', '404'):
            return None, None
        raise


def read():
    db, tag = get_json('library.json')
    db = db or get_json('songs.json')[0] or {'version': 1}
    db.setdefault('songs', [])
    db.setdefault('artistImages', {})
    LIST.write_text(json.dumps(db), 'utf-8')
    return db, tag


def put(key, body, kind, cache='public, max-age=31536000, immutable', **extra):
    s3().put_object(Bucket=cfg[2], Key=key, Body=body, ContentType=kind, CacheControl=cache, **extra)


def change(edit):
    """Saves only if nobody else saved in between, otherwise reads again and retries."""
    for attempt in range(8):
        db, tag = read()
        edit(db['songs'])
        db['updatedAt'] = int(time.time() * 1000)
        body = json.dumps(db).encode()
        try:
            put('library.json', body, 'application/json', 'no-cache',
                **({'IfMatch': tag} if tag else {'IfNoneMatch': '*'}))
        except ClientError as e:
            if e.response['ResponseMetadata']['HTTPStatusCode'] != 412:
                raise
            time.sleep(0.3 * (attempt + 1))
            continue
        app = get_json('app.json')[0]
        if not app or app.get('legacy', True):
            put('songs.json', body, 'application/json', 'no-cache')
        LIST.write_text(json.dumps(db), 'utf-8')
        return db
    raise RuntimeError('Another admin is saving. Try again.')


def local(key):
    return SONGS / key.replace('/', '_')


def sync():
    want = {local(s['file']): s['file'] for s in read()[0]['songs']}
    for f in SONGS.iterdir():
        if f not in want:
            try:
                f.unlink()
            except OSError:
                pass  # being played: removed next time
    for i, (f, key) in enumerate(want.items(), 1):
        if not f.exists():
            say(f'Saving songs {i}/{len(want)}')
            s3().download_file(cfg[2], key, str(f))


def same(t):
    return ''.join(c for c in t.lower() if c.isalnum())


def upload(path):
    p = Path(path)
    data = p.read_bytes()
    sid = hashlib.sha256(data).hexdigest()[:16]
    meta = mutagen.File(p, easy=True)
    tag = lambda k: (meta.get(k) or [''])[0] if meta is not None else ''
    title, artist = tag('title') or p.stem, tag('artist')
    if not artist and ' - ' in title:
        artist, title = title.split(' - ', 1)
    artist = artist or 'Unknown Artist'
    if any(s['id'] == sid or (same(s['title']), same(s['artist'])) == (same(title), same(artist))
           for s in read()[0]['songs']):
        return
    ext = p.suffix[1:].lower()
    key = f'music/{sid}.{ext}'
    put(key, data, mimetypes.guess_type(p.name)[0] or 'audio/mpeg')
    song = dict(id=sid, title=title, artist=artist, artists=[artist], credit=artist, album=tag('album'),
                year=None, genre=tag('genre'), size=len(data), format=ext, file=key, cover=None,
                durationSec=round(meta.info.length, 1) if meta is not None else 0,
                addedAt=int(time.time() * 1000), addedBy=cfg[0])
    change(lambda songs: songs.insert(0, song) if all(s['id'] != sid for s in songs) else None)


def delete(ids):
    gone = [s for s in read()[0]['songs'] if s['id'] in ids]
    db = change(lambda songs: songs.__setitem__(slice(None), [s for s in songs if s['id'] not in ids]))
    used = json.dumps(db)
    for s in gone:
        for key in (s.get('file'), s.get('cover')):
            if key and key not in used:
                s3().delete_object(Bucket=cfg[2], Key=key)


def mci(cmd):
    out = ctypes.create_unicode_buffer(128)
    if ctypes.windll.winmm.mciSendStringW(cmd, out, 127, 0):
        raise RuntimeError('Windows cannot play this file')
    return out.value


def songs():
    try:
        return json.loads(LIST.read_text('utf-8'))['songs']
    except (OSError, ValueError):
        return []


def say(text):
    root.after(0, status.set, text)


def show(*_):
    tree.delete(*tree.get_children())
    for s in songs():
        who = s.get('credit') or s['artist']
        if find.get().lower() in f"{s['title']} {who}".lower():
            tree.insert('', 'end', s['id'], values=(s['title'], who, 'Yes' if local(s['file']).exists() else ''))


def job(work=lambda: None):
    def run():
        try:
            work()
            root.after(0, show)
            sync()
            say('All songs saved')
        except NoNet:
            say('No internet. Saved songs still play.')
        except Exception as e:
            say(str(e)[:200])
        root.after(0, show)
    if cfg:
        say('Working…')
        pool.submit(run)


def connect():
    global cfg
    values = []
    for label in ('Your name', 'Cloudflare account ID', 'Bucket name', 'Access key ID', 'Secret access key'):
        v = simpledialog.askstring('Connect your bucket', label, parent=root,
                                   show='*' if 'Secret' in label else None)
        if not v:
            return
        values.append(v.strip())
    cfg = values
    keyring.set_password('KnightAdmin', 'cfg', json.dumps(cfg))
    job()


def play(*_):
    sel = tree.selection()
    s = next((s for s in songs() if sel and s['id'] == sel[0]), None)
    if not s:
        return
    try:
        try:
            mci('close song')
        except RuntimeError:
            pass
        mci(f'open "{local(s["file"])}" type mpegvideo alias song')
        mci('play song')
        status.set(f"Playing {s['title']}")
    except RuntimeError as e:
        status.set(str(e) if local(s['file']).exists() else 'Not saved yet')


def pause():
    try:
        mci('pause song' if mci('status song mode') == 'playing' else 'resume song')
    except RuntimeError:
        pass


def add():
    for path in filedialog.askopenfilenames(filetypes=[('Audio', '*.mp3 *.m4a *.wav *.flac *.ogg')]):
        job(lambda path=path: upload(path))


def edit():
    sel = tree.selection()
    s = next((s for s in songs() if sel and s['id'] == sel[0]), None)
    if not s:
        return
    title = simpledialog.askstring('Edit', 'Title', initialvalue=s['title'], parent=root)
    names = title and simpledialog.askstring('Edit', 'Artists, separated by commas',
                                             initialvalue=s.get('credit') or s['artist'], parent=root)
    artists = [a.strip() for a in (names or '').split(',') if a.strip()]
    if not artists:
        return

    def apply(items):
        for x in items:
            if x['id'] == s['id']:
                x.update(title=title.strip(), artist=artists[0], artists=artists, credit=', '.join(artists))
    job(lambda: change(apply))


def remove():
    ids = set(tree.selection())
    if ids and messagebox.askyesno('Delete', f'Delete {len(ids)} song(s) for everyone?'):
        job(lambda: delete(ids))


root = tk.Tk()
root.title('K-night Admin')
root.geometry('900x600')
bar = ttk.Frame(root, padding=8)
bar.pack(fill='x')
for text, cmd in (('Add songs', add), ('Edit', edit), ('Delete', remove), ('Play', play),
                  ('Pause / resume', pause), ('Refresh', job), ('Connect', connect)):
    ttk.Button(bar, text=text, command=cmd).pack(side='left', padx=2)
find = tk.StringVar()
find.trace_add('write', show)
ttk.Entry(root, textvariable=find).pack(fill='x', padx=8)
tree = ttk.Treeview(root, columns=('t', 'a', 's'), show='headings')
for col, name, width in (('t', 'Title', 420), ('a', 'Artist', 300), ('s', 'Saved', 60)):
    tree.heading(col, text=name)
    tree.column(col, width=width)
tree.pack(fill='both', expand=True, padx=8, pady=8)
tree.bind('<Double-1>', play)
status = tk.StringVar(value='' if cfg else 'Press Connect to add your bucket keys')
ttk.Label(root, textvariable=status, padding=8).pack(fill='x')
show()
job()
root.mainloop()
os._exit(0)  # don't wait for a long download after the window closes
