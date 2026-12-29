package com.knight.get

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The switches on the Settings screen. */
object Prefs {
    private lateinit var sp: SharedPreferences

    /** Download every song in the library to this phone. */
    var keepAll by mutableStateOf(false)
        private set

    /** Do not use mobile data for saving songs to the phone. */
    var wifiOnly by mutableStateOf(false)
        private set

    /** Fill in missing genres by asking music sites, like the web admin does. */
    var autoSort by mutableStateOf(true)
        private set

    fun init(c: Context) {
        sp = c.getSharedPreferences("app", 0)
        keepAll = sp.getBoolean("keepAll", false)
        wifiOnly = sp.getBoolean("wifiOnly", false)
        autoSort = sp.getBoolean("autoSort", true)
    }

    fun set(name: String, value: Boolean) {
        when (name) {
            "keepAll" -> keepAll = value
            "wifiOnly" -> wifiOnly = value
            "autoSort" -> autoSort = value
        }
        sp.edit().putBoolean(name, value).apply()
    }
}
