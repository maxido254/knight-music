"""K-night Downloader: a small window that starts the download server and gives admins its address."""
import ctypes, json, os, queue, re, secrets, shutil, subprocess, sys, threading, webbrowser
from pathlib import Path

HOME = Path(os.environ.get('APPDATA') or Path.home()) / 'KnightDownloader'
HOME.mkdir(parents=True, exist_ok=True)
if sys.stdout is None:  # a window app has no console, but libraries still print
    sys.stdout = sys.stderr = open(HOME / 'log.txt', 'w', encoding='utf-8')
APP = Path(sys.executable if getattr(sys, 'frozen', False) else __file__).resolve().parent
os.environ['PATH'] = str(APP / 'bin') + os.pathsep + os.environ.get('PATH', '')  # ffmpeg and deno

import server  # noqa: E402

NO_WINDOW = getattr(subprocess, 'CREATE_NO_WINDOW', 0)


def password():
    f = HOME / 'password.txt'
    if not f.exists():
        f.write_text(secrets.token_urlsafe(12), encoding='utf-8')
    return f.read_text(encoding='utf-8').strip()


def tailscale():
    fixed = Path(os.environ.get('ProgramFiles', r'C:\Program Files')) / 'Tailscale' / 'tailscale.exe'
    return str(fixed) if fixed.exists() else shutil.which('tailscale')


def run(*args):
    return subprocess.run([tailscale(), *args], capture_output=True, text=True, encoding='utf-8',
                          errors='replace', timeout=60, creationflags=NO_WINDOW)


def turn_on(say):
    """Publishes the server through Tailscale Funnel and returns its fixed web address."""
    if not tailscale():
        webbrowser.open('https://tailscale.com/download/windows')
        raise RuntimeError('Install Tailscale from the page that opened, sign in, then press Start again.')
    status = json.loads(run('status', '--json').stdout or '{}')
    if status.get('BackendState') != 'Running':
        raise RuntimeError('Open Tailscale (near the clock), sign in, then press Start again.')
    p = subprocess.Popen([tailscale(), 'funnel', '--bg', str(server.PORT)], stdout=subprocess.PIPE,
                         stderr=subprocess.STDOUT, text=True, encoding='utf-8', errors='replace',
                         creationflags=NO_WINDOW)
    timer = threading.Timer(300, p.kill)
    timer.start()
    out = ''
    for line in p.stdout:
        out += line
        link = re.search(r'https://login\.tailscale\.com/\S+', line)
        if link:  # first time only: Tailscale asks you to allow Funnel in the browser
            webbrowser.open(link.group())
            say('Press the button to allow Funnel in the page that opened. Waiting…')
    timer.cancel()
    if p.wait() != 0:
        raise RuntimeError('Tailscale could not switch on Funnel: ' + out.strip()[-200:])
    return 'https://' + status['Self']['DNSName'].rstrip('.')


class App:
    def __init__(self, root):
        import tkinter as tk
        from tkinter import ttk
        self.root, self.httpd, self.events = root, None, queue.Queue()
        root.title('K-night Downloader')
        root.resizable(False, False)
        root.protocol('WM_DELETE_WINDOW', self.close)
        box = ttk.Frame(root, padding=20)
        box.grid()
        self.status = tk.StringVar(value='Stopped. Press Start.')
        self.address = tk.StringVar()
        ttk.Label(box, textvariable=self.status, wraplength=420).grid(columnspan=3, sticky='w', pady=(0, 12))
        for row, (name, var) in enumerate([('Server address', self.address),
                                           ('Password', tk.StringVar(value=password()))], start=1):
            ttk.Label(box, text=name).grid(row=row, column=0, sticky='w', pady=4)
            ttk.Entry(box, textvariable=var, width=40, state='readonly').grid(row=row, column=1, padx=8)
            ttk.Button(box, text='Copy', command=lambda v=var: self.copy(v.get())).grid(row=row, column=2)
        self.button = ttk.Button(box, text='Start', command=self.toggle)
        self.button.grid(row=3, columnspan=3, sticky='we', pady=(14, 0), ipady=6)
        self.poll()

    def copy(self, text):
        self.root.clipboard_clear()
        self.root.clipboard_append(text)

    def awake(self, on):
        if sys.platform == 'win32':  # keeps the laptop from sleeping while the server is on
            ctypes.windll.kernel32.SetThreadExecutionState(0x80000001 if on else 0x80000000)

    def toggle(self):
        if self.httpd:
            return self.stop()
        self.button.state(['disabled'])
        self.status.set('Starting…')
        threading.Thread(target=self.start, daemon=True).start()

    def start(self):
        try:
            address = turn_on(lambda text: self.events.put(('say', text)))
            server.PASSWORD = password()
            self.events.put(('on', (server.start(), address)))
        except Exception as e:
            self.events.put(('error', str(e)))

    def poll(self):
        while not self.events.empty():
            kind, value = self.events.get()
            if kind == 'say':
                self.status.set(value)
                continue
            self.button.state(['!disabled'])
            if kind == 'error':
                self.status.set(value)
            else:
                self.httpd, address = value
                self.address.set(address)
                self.awake(True)
                self.button.config(text='Stop')
                self.status.set('Running. Send the address and password to your admins, and keep this window open.')
        self.root.after(200, self.poll)

    def stop(self):
        try:
            run('funnel', '--https=443', 'off')
        finally:
            self.httpd.shutdown()
            self.httpd.server_close()
            self.httpd = None
            self.awake(False)
            self.button.config(text='Start')
            self.status.set('Stopped. Press Start.')

    def close(self):
        if self.httpd:
            self.stop()
        self.root.destroy()


def selftest():
    """Run by the build: checks that everything the app needs was packed with it."""
    import tkinter, yt_dlp_ejs  # noqa: F401
    missing = [x for x in ('ffmpeg', 'ffprobe', 'deno') if not shutil.which(x)]
    server.start().shutdown()
    sys.exit(f'missing: {missing}' if missing else 0)


if __name__ == '__main__':
    if '--selftest' in sys.argv:
        selftest()
    import tkinter
    root = tkinter.Tk()
    App(root)
    root.mainloop()
