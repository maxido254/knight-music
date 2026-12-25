@echo off
cd /d "%~dp0"
python -m pip install -U "yt-dlp[default]" mutagen
python knight_dl.py
pause
