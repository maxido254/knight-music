# K-night Music

Free music storage and admin website for the K-night Media Player app.

- **Songs and covers live in a Cloudflare R2 bucket** (10 GB free, no charge for downloads).
- **This page is the admin website**, hosted free on GitHub Pages. It uploads straight from your browser to the bucket.
- Artist, album, year and cover are read from each file's tags; songs are grouped by artist.
- `songs.json` in the bucket is the library list. The app checks it every 30 seconds and when the phone reconnects, so new uploads show up almost immediately.

## Setup (about 5 minutes, one time)

**1. Create the bucket.** Cloudflare dashboard → R2 Object Storage → Create bucket, name it `knight-music`. (R2 asks for a card to turn on; the free 10 GB is not charged.)

**2. Make it readable by the app.** Bucket → Settings → Public access → enable the **r2.dev subdomain**. Copy the address (`https://pub-….r2.dev`).

**3. Allow this page to upload.** Bucket → Settings → CORS policy → add:

```json
[
  {
    "AllowedOrigins": ["https://maxido254.github.io"],
    "AllowedMethods": ["GET", "PUT", "DELETE", "HEAD"],
    "AllowedHeaders": ["*"],
    "ExposeHeaders": ["ETag"],
    "MaxAgeSeconds": 3600
  }
]
```

**4. Make upload keys.** R2 → Manage API tokens → Create API token → **Object Read & Write**, limited to this bucket. Copy the **Access Key ID** and **Secret Access Key**. Your **Account ID** is on the R2 overview page.

**5. Connect.** Open the admin page (`https://maxido254.github.io/knight-music/`), press **Connect**, paste the five values.

**6. In the phone app:** Music tab → paste the same public `r2.dev` address.

## Download tab
The admin page can fetch songs with yt-dlp from a phone or computer, with your Windows laptop doing the downloading. Set it up once: [downloader/README.md](downloader/README.md).

## Notes
- The keys are saved only in your browser's storage. Use a computer you trust, and press **Disconnect** on shared ones.
- The r2.dev address is for light use; for heavy traffic add a custom domain to the bucket later.
- Everything in a public bucket is public, so only upload music you have the right to share.
- Delete or edit songs on the Songs page. Editing changes the library list only, not the tags inside the file.
