# K-night download server

Runs yt-dlp online so admins can download from the website on any phone or computer.

## Set up once (one person, all taps, no commands)
1. Sign in to [Render](https://dashboard.render.com) with GitHub.
2. Press [![Deploy to Render](https://render.com/images/deploy-to-render-button.svg)](https://render.com/deploy?repo=https://github.com/maxido254/knight-music) then **Apply**, and wait for it to say **Live**.
3. Open the **knight-downloader** service. Copy its address (`https://….onrender.com`).
4. Under **Environment**, reveal and copy **DOWNLOAD_PASSWORD**.
5. Send the address and password privately to your admins.

## For admins
Open the admin page, tap **Download**, fill in **Server settings** once, then type a song name or paste a link.

## Good to know
- The free server sleeps after 15 minutes without use. The first download then takes a minute or two.
- Render's free plan has monthly limits on running time and traffic.
- **Downloads stopped working:** in Render choose **Manual Deploy → Clear build cache & deploy**. This updates yt-dlp.
- **YouTube blocked:** YouTube often refuses online servers. Choose **Search SoundCloud** instead. You can also add a `cookies.txt` as a Render **Secret File**; use a spare Google account, since it can get banned.
- Only download music you have the right to share: the bucket is public.
