package com.knight.get

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

/** yt-dlp on the phone itself. No computer is needed. */
object Engine {
    private var ready = false

    @Synchronized
    fun ensure(c: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(c.applicationContext)
        FFmpeg.getInstance().init(c.applicationContext)
        ready = true
    }

    /** Sites change often, so yt-dlp is refreshed about once a day, in the background, before it is needed. */
    @Synchronized
    fun update(c: Context, force: Boolean = false) {
        ensure(c)
        val prefs = c.getSharedPreferences("app", 0)
        if (!force && System.currentTimeMillis() - prefs.getLong("updated", 0) < 86_400_000L) return
        YoutubeDL.getInstance().updateYoutubeDL(c.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        prefs.edit().putLong("updated", System.currentTimeMillis()).apply()
    }
}
