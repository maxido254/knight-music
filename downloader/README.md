# K-night Downloader (Windows)

Your laptop does the downloading. Admins use the **Download** tab of the website on any phone or computer.

## Set up once, on the laptop
1. Install [Tailscale](https://tailscale.com/download/windows) and sign in.
2. Download [KnightDownloader.zip](https://github.com/maxido254/knight-music/releases/download/downloader/KnightDownloader.zip), right-click it and choose **Extract All**.
3. Open the folder and double-click **KnightDownloader.exe**. If Windows warns about an unknown app, choose **More info → Run anyway**.
4. Press **Start**. The first time, a web page asks you to allow Funnel. Allow it.
5. Use **Copy** to send the address and password privately to your admins.

## Every time
Open the app and press **Start**. Keep it open, keep the laptop plugged in and online, and leave the lid open.
A new address can take up to 10 minutes to work the first time.

## For admins
Open the admin page, tap **Download**, fill in **Server settings** once, then search an artist or song (or paste a link), tick the songs you want and press Download selected.

## If downloads stop working
On GitHub open **Actions → Build Windows downloader → Run workflow**, wait for it to finish, then download the zip again. This updates yt-dlp.

Only download music you have the right to share: the bucket is public.
