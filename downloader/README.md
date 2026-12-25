# K-night downloader

Lets the **Download** tab of the admin page fetch songs with yt-dlp. It runs on your computer.

## Set up once
- **Windows:** in a terminal run `winget install Python.Python.3.13`, `winget install Gyan.FFmpeg` and `winget install DenoLand.Deno` (YouTube needs Deno).
- **Mac:** `brew install python ffmpeg deno`
- **Linux:** install `python3`, `python3-venv`, `ffmpeg` and Deno.

## Every time
1. Get this `downloader` folder (on the repository page: **Code → Download ZIP**, then unzip). Double-click `start.bat` (Windows) or run `sh start.sh`.
2. Open the admin page in Chrome, Edge or Firefox and go to **Download**.
3. If the browser asks to access apps on this device, choose **Allow**.

It updates yt-dlp on every start, which fixes most "download failed" errors.
Only download music you have the right to share: the bucket is public.
