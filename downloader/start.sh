#!/bin/sh
cd "$(dirname "$0")" || exit 1
[ -d .venv ] || python3 -m venv .venv
.venv/bin/pip install -q -U "yt-dlp[default]" mutagen
exec .venv/bin/python knight_dl.py
