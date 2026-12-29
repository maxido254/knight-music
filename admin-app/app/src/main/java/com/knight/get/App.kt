package com.knight.get

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Library.load(this)
        Offline.init(this)
        Queue.init(this)
        // Get yt-dlp ready in the background, so the first search or download does not wait for it.
        Thread({
            runCatching { Engine.ensure(this) }
            runCatching { Engine.update(this) }
        }, "engine-init").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
    }
}
